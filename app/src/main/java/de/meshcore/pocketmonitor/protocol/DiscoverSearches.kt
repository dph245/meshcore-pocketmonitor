package de.meshcore.pocketmonitor.protocol

import de.meshcore.pocketmonitor.rx.RxFrame
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class DiscoverPhase { AWAITING_REPLY, LISTENING, COMPLETE, FAILED, DISCONNECTED }

internal data class DiscoverReception(
    val response: MeshPayload.Discover.Response,
    val receivedAtMs: Long,
    val latencyMs: Long,
    val rxSnrDb: Double,
    val rssiDbm: Int,
    val duplicate: Boolean,
    val late: Boolean,
)

internal data class DiscoverRun(
    val tag: UInt,
    val journalName: String,
    val startedAtMs: Long,
    val startedElapsedMs: Long,
    val resolver: HopResolver,
    val phase: DiscoverPhase = DiscoverPhase.AWAITING_REPLY,
    val listenUntilMs: Long? = null,
    val message: String? = null,
    val receptions: List<DiscoverReception> = emptyList(),
    val omitted: Long = 0,
    val companionId: String? = null,
    val answers: Map<Pair<String, DiscoverInfo>, String> = emptyMap(),
) {
    val busy: Boolean get() = phase == DiscoverPhase.AWAITING_REPLY || phase == DiscoverPhase.LISTENING
}

internal data class DiscoverHistory(
    val runs: List<DiscoverRun> = emptyList(),
    val coolingDown: Boolean = false,
) {
    val busy: Boolean get() = runs.lastOrNull()?.busy == true
}

// A random start and odd step visit all 32-bit tags before repeating. Evicting a
// run must not let a delayed response match a newly assigned tag.
private fun discoverTags(): () -> UInt {
    var tag = Random.nextInt().toUInt()
    val step = Random.nextInt().toUInt() or 1u
    return { tag.also { tag += step } }
}

/** Updated on the GATT handler. The published history survives BLE reconnects. */
internal class DiscoverSearches(private val nextTag: () -> UInt = discoverTags()) {
    private val mutableHistory = MutableStateFlow(DiscoverHistory())
    val history = mutableHistory.asStateFlow()
    private var cooldownUntilMs = 0L
    private var receivingJournal: String? = null

    fun start(journalName: String, timeMs: Long, elapsedMs: Long, resolver: HopResolver, companionId: String? = null): DiscoverRun? {
        if (history.value.busy || elapsedMs < cooldownUntilMs) return null
        val runs = history.value.runs
        var tag = nextTag()
        while (runs.any { it.tag == tag }) tag = nextTag()
        val run = DiscoverRun(tag, journalName, timeMs, elapsedMs, resolver, companionId = companionId)
        cooldownUntilMs = elapsedMs + COOLDOWN_MS
        receivingJournal = journalName
        mutableHistory.value = DiscoverHistory(runs.takeLast(MAX_RUNS - 1) + run, coolingDown = true)
        return run
    }

    fun updateCooldown(elapsedMs: Long): Long {
        val remainingMs = (cooldownUntilMs - elapsedMs).coerceAtLeast(0)
        if (remainingMs == 0L) mutableHistory.value = history.value.copy(coolingDown = false)
        return remainingMs
    }

    fun accept(elapsedMs: Long) = updateLatest { run ->
        run.copy(phase = DiscoverPhase.LISTENING, listenUntilMs = elapsedMs + LISTEN_MS)
    }

    fun complete() = updateLatest { it.copy(phase = DiscoverPhase.COMPLETE) }

    fun fail(message: String) = updateLatest {
        it.copy(phase = DiscoverPhase.FAILED, message = message, receptions = emptyList(), omitted = 0)
    }

    fun disconnect(journalName: String, message: String) {
        if (receivingJournal != journalName) return
        receivingJournal = null
        updateLatest { run ->
            if (!run.busy) run else run.copy(
                phase = DiscoverPhase.DISCONNECTED,
                message = message,
                receptions = if (run.listenUntilMs != null) run.receptions else emptyList(),
                omitted = if (run.listenUntilMs != null) run.omitted else 0,
            )
        }
    }

    fun hasTarget(companionId: String?, request: CompanionAction.ReadDiscoverInfo): Boolean =
        companionId != null && history.value.runs.any { run ->
            run.tag == request.runTag && run.companionId == companionId &&
                run.receptions.any { it.response.fullPublicKey && it.response.publicKeyOrPrefix == request.key }
        }

    fun recordInfo(companionId: String?, request: CompanionAction.ReadDiscoverInfo, text: String) {
        if (!hasTarget(companionId, request)) return
        val state = history.value
        mutableHistory.value = state.copy(runs = state.runs.map { run ->
            if (run.tag != request.runTag) run
            else run.copy(answers = run.answers + ((request.key to request.info) to text))
        })
    }

    fun updateResolver(journalName: String, resolver: HopResolver) {
        val state = history.value
        mutableHistory.value = state.copy(runs = state.runs.map {
            if (it.journalName == journalName) it.copy(resolver = resolver) else it
        })
    }

    fun receive(journalName: String, frame: RxFrame, elapsedMs: Long) {
        if (receivingJournal != journalName || frame.code != CompanionProtocol.RF_LOG) return
        val header = frame.bytes.getOrNull(3)?.let { MeshHeader(it.toInt() and 0xff) } ?: return
        if (header.type != PacketType.CONTROL || !header.route.isDirect) return
        val event = CompanionEventDecoder.decode(frame.bytes) as? CompanionEvent.RadioRx ?: return
        val packet = MeshPacketDecoder.decode(event.radioBytes ?: return)
        val response = packet.payload as? MeshPayload.Discover.Response ?: return
        if (packet.status != DecodeStatus.DECODED || packet.pathLengthByte != 0 ||
            response.nodeType != CompanionContact.TYPE_REPEATER
        ) return

        val runs = history.value.runs
        val index = runs.indexOfLast { it.tag == response.tag.toUInt() }
        val run = runs.getOrNull(index) ?: return
        if (run.journalName != journalName || run.phase == DiscoverPhase.FAILED ||
            run.phase == DiscoverPhase.DISCONNECTED || elapsedMs < run.startedElapsedMs
        ) return

        if (run.receptions.size >= MAX_RECEPTIONS) {
            replace(index, run.copy(omitted = run.omitted + 1))
            return
        }

        val reception = DiscoverReception(
            response = response,
            receivedAtMs = frame.timeMs,
            latencyMs = elapsedMs - run.startedElapsedMs,
            rxSnrDb = event.snrDb ?: return,
            rssiDbm = event.rssiDbm ?: return,
            duplicate = run.receptions.any { it.response == response },
            late = run.listenUntilMs?.let { elapsedMs >= it } ?: false,
        )
        replace(index, run.copy(receptions = run.receptions + reception))
    }

    private fun updateLatest(update: (DiscoverRun) -> DiscoverRun) {
        val runs = history.value.runs
        runs.lastOrNull()?.let { replace(runs.lastIndex, update(it)) }
    }

    private fun replace(index: Int, run: DiscoverRun) {
        val state = history.value
        val runs = state.runs.toMutableList()
        runs[index] = run
        mutableHistory.value = state.copy(runs = runs)
    }

    companion object {
        const val MAX_RUNS = 20
        const val MAX_RECEPTIONS = 256
        const val COOLDOWN_MS = 2_000L
        const val LISTEN_MS = 8_000L
        const val REPLY_TIMEOUT_MS = 5_000L
    }
}
