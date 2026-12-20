package de.meshcore.pocketmonitor.protocol

import kotlin.math.roundToInt

internal enum class HfQuery(val command: String) {
    LBT("get lbt.stats"), CAD("get cad.stats"), CEILING("get cad.ceiling");

    fun parse(reply: String): HfReading? {
        val text = reply.trim()
        if (Regex("^(?:err(?:or)?|unknown|unsupported|disabled|fail(?:ed)?)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(text)) return null
        return when (this) {
            LBT -> {
                val counts = Regex("""(?:^|\s)(\w+):(\d+)(?:ms|s)?(?=\s|\(|$)""")
                    .findAll(text).mapNotNull { m ->
                        m.groupValues[2].toLongOrNull()?.let { m.groupValues[1] to it }
                    }.toMap()
                val clear = counts["clr"] ?: return null
                val busy = counts["busy"] ?: return null
                LbtReading(counts, rate(busy, clear.toDouble() + busy))
            }
            CAD -> parseCad(text)
            CEILING -> Regex("""^(?:cad\.ceiling[:=]\s*)?(\d+)(?=\s|$)""").find(text)
                ?.groupValues?.get(1)?.toLongOrNull()?.let(::CeilingReading)
        }
    }
}

internal sealed interface HfReading
internal data class CeilingReading(val value: Long) : HfReading
internal data class LbtReading(val counts: Map<String, Long>, val busyPercent: Int?) : HfReading
internal data class CadPoint(
    val offset: Int, val peak: Int, val current: Boolean,
    val probes: Long, val busy: Long?, val falsePositive: Long?, val truePositive: Long?, val incomplete: Long?,
) {
    val falsePercent = falsePositive?.let { rate(it, probes.toDouble()) }
}

internal data class RssiSampler(
    val spread: Double, val zeroPercent: Int, val bursts: Long?, val counters: Map<String, Long>,
)
internal data class CadReading(
    val mode: String, val offset: Int, val peak: Int, val base: Int?, val symbols: Int?,
    val busyCap: Int?, val sampler: RssiSampler?, val points: List<CadPoint>,
) : HfReading

private fun rate(count: Long, total: Double): Int? =
    if (total <= 0 || count > total) null else (100.0 * count / total).roundToInt()

private fun parseCad(text: String): CadReading? {
    fun field(pattern: String) = Regex("""(?:^|\s)$pattern""").find(text)?.groupValues
    val mode = field("""a:(on|off|tmp)\b""")?.get(1) ?: return null
    val offset = field("""o:([+-]?\d+)\b""")?.get(1)?.toIntOrNull() ?: return null
    val peak = field("""pk:(\d+)\b(?:\(b(\d+)(?:/(\d+)s)?\))?""") ?: return null
    val sampler = field("""sp:(\d+(?:\.\d+)?)/(\d+)%(?:\((\d+)([^)]*)\))?""")?.let { s ->
        val spread = s[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@let null
        val zero = s[2].toIntOrNull()?.takeIf { it in 0..100 } ?: return@let null
        val counts = Regex("""(?:\s|/)([a-z]+)(\d+)\b""").findAll(s[4]).mapNotNull { m ->
            m.groupValues[2].toLongOrNull()?.let { m.groupValues[1] to it }
        }.toMap()
        RssiSampler(spread, zero, s[3].toLongOrNull(), counts)
    }
    val points = text.lineSequence().mapNotNull { line ->
        val match = Regex("""^(\*?)\s*([+-]?\d+)\((\d+)\)""").find(line.trim()) ?: return@mapNotNull null
        val (_, sign, level, pk) = match.groupValues
        val counts = Regex("""\s(\d+)([pbftu])\b""").findAll(line).mapNotNull { m ->
            m.groupValues[1].toLongOrNull()?.let { m.groupValues[2] to it }
        }.toMap()
        val relative = level.toIntOrNull() ?: return@mapNotNull null
        CadPoint(relative, pk.toIntOrNull() ?: return@mapNotNull null, sign == "*" || relative == offset,
            counts["p"] ?: return@mapNotNull null, counts["b"], counts["f"], counts["t"], counts["u"])
    }.toList()
    return CadReading(mode, offset, peak[1].toIntOrNull() ?: return null, peak[2].toIntOrNull(),
        peak[3].toIntOrNull(), field("""bc:(\d+)%""")?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 },
        sampler, points)
}

internal data class HfSample(val reading: HfReading, val time: Long, val failed: Boolean = false) {
    fun stale(now: Long) = failed || now - time !in 0L until 120_000L
}

// A new instance belongs to each transport session. Only an outstanding ticket can change it.
internal class HfSession(val id: String) {
    class Ticket(val query: HfQuery)
    private val unsupported = mutableSetOf<HfQuery>()
    private val attempted = mutableSetOf<HfQuery>()
    private var pending: Ticket? = null
    var samples = emptyMap<HfQuery, HfSample>()
        private set
    val busy get() = pending != null

    fun queries(refresh: Boolean) = HfQuery.entries.filter {
        it !in attempted || (refresh && it in samples && it !in unsupported)
    }

    fun begin(query: HfQuery): Ticket? {
        if (busy || query !in queries(true)) return null
        return Ticket(query).also { pending = it }
    }

    fun complete(ticket: Ticket, reply: String?, now: Long) {
        if (pending !== ticket) return
        pending = null
        val query = ticket.query
        attempted += query
        val text = reply?.trim().orEmpty()
        if (text.startsWith("Unknown command", ignoreCase = true) ||
            text.startsWith("Unsupported", ignoreCase = true)) unsupported += query
        val reading = reply?.let(query::parse)
        val sample = if (reading != null) HfSample(reading, now)
            else samples[query]?.copy(failed = true) ?: return
        samples = samples + (query to sample)
    }
}
