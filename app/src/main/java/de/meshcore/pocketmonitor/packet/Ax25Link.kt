package de.meshcore.pocketmonitor.packet

import de.meshcore.pocketmonitor.packet.Ax25Control.*

/** A single modulo-8 link. Mutated serially by the KISS session owner. */
internal class Ax25Link {
    enum class Phase { DOWN, CONNECTING, UP, RELEASING }
    enum class Result { CLOSED, REMOTE_CLOSED, REFUSED, TIMEOUT, RESET, TRANSPORT_LOST }
    enum class Delivery { RECEIVED, PENDING, ACKNOWLEDGED, UNCONFIRMED }

    data class Message(val text: String, val delivery: Delivery)
    data class Route(val local: Ax25Station, val peer: Ax25Station, val via: List<Ax25Station>)
    data class State(
        val phase: Phase = Phase.DOWN,
        val route: Route? = null,
        val result: Result? = null,
        val remoteBusy: Boolean = false,
        val waitingForAck: Boolean = false,
        val draining: Boolean = false,
        val messages: List<Message> = emptyList(),
    ) {
        val canSend get() = phase == Phase.UP && !remoteBusy && !waitingForAck && !draining
    }

    class Output(val frame: Ax25ConnectedFrame)

    var state = State()
        private set
    var deadline: Long? = null
        private set
    private val replies = ArrayDeque<Output>()
    private var queued: Output? = null
    private var awaiting: Output? = null
    private var handedOff = false
    private var retries = 0
    private var replays = 0
    private var dataStarted = false
    private var controlStarted = false
    private var vs = 0
    private var vr = 0
    private var hadInput = false
    private var rejectSent = false
    private var pendingText: ByteArray? = null

    fun connect(route: Route) {
        if (state.phase != Phase.DOWN || route.local == route.peer || route.via.size > Ax25Address.MAX_VIA) return
        start(route, Phase.CONNECTING)
        schedule(frame(route, SABM, command = true, pf = true))
    }

    fun send(text: String) {
        val route = state.route ?: return
        if (!state.canSend || text.isBlank()) return
        val bytes = text.encodeToByteArray()
        if (bytes.size > Ax25ConnectedFrame.maxTextBytes(route.via.size)) return
        pendingText = bytes
        state = state.copy(waitingForAck = true)
        append(text, Delivery.PENDING)
        scheduleData()
    }

    fun disconnect() {
        when (state.phase) {
            Phase.CONNECTING -> state = state.copy(draining = true)
            Phase.UP -> if (state.waitingForAck) {
                state = state.copy(draining = true)
            } else {
                beginRelease()
            }
            else -> Unit
        }
    }

    fun transportLost() {
        if (state.phase != Phase.DOWN) finish(Result.TRANSPORT_LOST)
        replies.clear()
    }

    fun takeOutput(): Output? {
        replies.removeFirstOrNull()?.let { return it }
        return queued?.also {
            queued = null
            handedOff = true
            when (it.frame.control) {
                I -> dataStarted = true
                SABM, DISC -> controlStarted = true
                else -> Unit
            }
        }
    }

    fun written(output: Output, now: Long) {
        if (awaiting === output) deadline = now + T1_MS
    }

    fun tick(now: Long) {
        val due = deadline ?: return
        if (now < due) return
        when (state.phase) {
            Phase.CONNECTING, Phase.RELEASING -> {
                if (retryOrFinish()) {
                    val control = if (state.phase == Phase.CONNECTING) SABM else DISC
                    schedule(frame(checkNotNull(state.route), control, command = true, pf = true))
                }
            }
            Phase.UP -> if (retryOrFinish()) poll()
            Phase.DOWN -> stopWaiting()
        }
    }

    fun receive(input: Ax25ConnectedFrame, local: Ax25Station, acceptIncoming: Boolean, now: Long) {
        val phase = state.phase
        val active = state.route.takeIf { phase != Phase.DOWN }
        if (input.destination != (active?.local ?: local) || input.source == input.destination ||
            input.via.any { !it.repeated }
        ) return
        val incoming = Route(input.destination, input.source, input.via.asReversed().map { it.station })
        if (active?.peer == incoming.peer && active != incoming) return

        if (input.command && input.control == SABM) {
            when {
                phase == Phase.DOWN && acceptIncoming -> {
                    start(incoming, Phase.UP)
                    reply(incoming, UA, input.pollFinal)
                }
                active == incoming && phase == Phase.CONNECTING -> reply(incoming, UA, input.pollFinal)
                active == incoming && phase == Phase.UP && !state.draining -> {
                    if (state.waitingForAck) {
                        finish(Result.RESET)
                        reply(incoming, DM, input.pollFinal)
                    } else {
                        resetSequences()
                        reply(incoming, UA, input.pollFinal)
                    }
                }
                phase != Phase.DOWN || acceptIncoming -> reply(incoming, DM, input.pollFinal)
            }
            return
        }

        if (input.command && input.control == DISC) {
            if (active == incoming) {
                finish(Result.REMOTE_CLOSED)
                reply(incoming, UA, input.pollFinal)
            } else if (active != null || acceptIncoming) {
                reply(incoming, DM, input.pollFinal)
            }
            return
        }
        if (active != incoming) {
            if (input.command && input.pollFinal && (active != null || acceptIncoming)) reply(incoming, DM, true)
            return
        }

        val responseFinal = !input.command && input.pollFinal
        when (phase) {
            Phase.CONNECTING, Phase.RELEASING -> {
                if (!responseFinal || !controlStarted) return
                when (input.control) {
                    UA -> if (phase == Phase.RELEASING) finish(Result.CLOSED) else {
                        stopWaiting()
                        retries = 0
                        state = state.copy(phase = Phase.UP)
                        if (state.draining) beginRelease()
                    }
                    DM -> finish(if (phase == Phase.CONNECTING) Result.REFUSED else Result.CLOSED)
                    else -> Unit
                }
            }
            Phase.UP -> {
                when (input.control) {
                    DM -> if (!input.pollFinal || pollOutstanding()) finish(Result.REMOTE_CLOSED)
                    I -> if (validAck(input.nr)) {
                        acknowledge(input.nr)
                        receiveData(incoming, input)
                        if (state.remoteBusy && awaiting == null && deadline == null) deadline = now + T1_MS
                    }
                    RR, RNR, REJ -> if (validAck(input.nr) && (!responseFinal || pollOutstanding())) {
                        receiveSupervisory(incoming, input, responseFinal, now)
                    }
                    else -> Unit
                }
                if (state.phase == Phase.UP && state.draining && !state.waitingForAck) beginRelease()
            }
            Phase.DOWN -> Unit
        }
    }

    private fun receiveData(route: Route, input: Ax25ConnectedFrame) {
        when {
            input.ns == vr -> {
                vr = next(vr)
                hadInput = true
                rejectSent = false
                val text = Ax25UiFrame(input.destination, input.source, input.via, input.pollFinal,
                    Ax25Ui.TEXT_PID, input.information).textForMonitor()
                append(text, Delivery.RECEIVED)
                reply(route, RR, input.pollFinal)
            }
            hadInput && next(input.ns) == vr -> reply(route, RR, input.pollFinal)
            !rejectSent || input.pollFinal -> {
                rejectSent = true
                reply(route, REJ, input.pollFinal)
            }
        }
    }

    private fun receiveSupervisory(route: Route, input: Ax25ConnectedFrame, responseFinal: Boolean, now: Long) {
        val wasBusy = state.remoteBusy
        if (input.command && input.pollFinal) reply(route, RR, true)
        acknowledge(input.nr)
        state = state.copy(remoteBusy = input.control == RNR)

        if (state.remoteBusy) {
            if (responseFinal || !pollOutstanding()) {
                // Leave an in-flight enquiry alone until its Final or T1. Never send queued I while busy.
                if (responseFinal || queued?.frame?.control == I) stopWaiting()
                if (awaiting == null && deadline == null) deadline = now + T1_MS
            }
        } else if (responseFinal || (input.control == REJ || wasBusy) && !pollOutstanding()) {
            if (queued?.frame?.control == I) return
            stopWaiting()
            retries = 0
            if (state.waitingForAck) {
                if (!dataStarted || replays < N2) {
                    if (dataStarted) replays++
                    scheduleData()
                } else {
                    giveUp()
                }
            }
        }
    }

    private fun validAck(nr: Int) = nr == vs || state.waitingForAck && nr == next(vs) && dataStarted

    private fun acknowledge(nr: Int) {
        if (nr == vs) return
        vs = nr
        pendingText = null
        dataStarted = false
        retries = 0
        replays = 0
        setDelivery(Delivery.ACKNOWLEDGED)
        state = state.copy(waitingForAck = false)
        if (!pollOutstanding()) stopWaiting()
    }

    private fun pollOutstanding() = handedOff && awaiting?.frame?.control == RR

    private fun poll() = schedule(frame(checkNotNull(state.route), RR, command = true, pf = true, nr = vr))

    private fun scheduleData() {
        val route = checkNotNull(state.route)
        schedule(frame(route, I, command = true, pf = false, ns = vs, nr = vr, info = checkNotNull(pendingText)))
    }

    private fun retryOrFinish(): Boolean {
        if (retries < N2) {
            retries++
            return true
        }
        giveUp()
        return false
    }

    private fun giveUp() {
        if (state.draining) {
            setDelivery(Delivery.UNCONFIRMED)
            state = state.copy(waitingForAck = false)
            pendingText = null
            beginRelease()
        } else {
            finish(Result.TIMEOUT)
        }
    }

    private fun beginRelease() {
        val route = checkNotNull(state.route)
        stopWaiting()
        retries = 0
        controlStarted = false
        state = state.copy(phase = Phase.RELEASING, draining = false, remoteBusy = false)
        schedule(frame(route, DISC, command = true, pf = true))
    }

    private fun start(route: Route, phase: Phase) {
        resetSequences()
        // A release response from the previous link may still be waiting for the serial writer.
        state = State(phase = phase, route = route)
    }

    private fun resetSequences() {
        stopWaiting()
        retries = 0
        replays = 0
        controlStarted = false
        vs = 0
        vr = 0
        hadInput = false
        rejectSent = false
        pendingText = null
        dataStarted = false
        state = state.copy(remoteBusy = false)
    }

    private fun finish(result: Result) {
        stopWaiting()
        replies.clear()
        pendingText = null
        setDelivery(Delivery.UNCONFIRMED)
        state = state.copy(phase = Phase.DOWN, result = result, remoteBusy = false, waitingForAck = false, draining = false)
    }

    private fun append(text: String, delivery: Delivery) {
        val messages = state.messages + Message(text, delivery)
        val firstRemovable = messages.indexOfFirst { it.delivery != Delivery.PENDING }
        state = state.copy(messages = if (messages.size > MAX_MESSAGES) {
            messages.filterIndexed { index, _ -> index != firstRemovable }
        } else messages)
    }

    private fun setDelivery(delivery: Delivery) {
        state = state.copy(messages = state.messages.map {
            if (it.delivery == Delivery.PENDING) it.copy(delivery = delivery) else it
        })
    }

    private fun schedule(frame: Ax25ConnectedFrame) {
        stopWaiting()
        val output = Output(frame)
        awaiting = output
        queued = output
    }

    private fun stopWaiting() {
        deadline = null
        awaiting = null
        queued = null
        handedOff = false
    }

    private fun reply(route: Route, control: Ax25Control, final: Boolean) {
        val frame = frame(route, control, command = false, pf = final, nr = if (control.supervisory) vr else 0)
        if (replies.any { it.frame == frame }) return
        if (replies.size == MAX_REPLIES) replies.removeLast()
        replies.addLast(Output(frame))
    }

    private fun frame(
        route: Route, control: Ax25Control, command: Boolean, pf: Boolean,
        ns: Int = 0, nr: Int = 0, info: ByteArray = NO_INFORMATION,
    ) = Ax25ConnectedFrame(route.local, route.peer, route.via.map { Ax25Hop(it, false) }, control, command, pf, ns, nr, info)

    private fun next(sequence: Int) = (sequence + 1) and 7

    companion object {
        private val NO_INFORMATION = byteArrayOf()
        const val T1_MS = 10_000L
        const val N2 = 2
        private const val MAX_MESSAGES = 100
        private const val MAX_REPLIES = 8
    }
}
