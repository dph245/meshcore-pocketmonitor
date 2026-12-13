package de.meshcore.pocketmonitor.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal enum class RepeaterAccess(val label: String) {
    GUEST("Gast"), READ_ONLY("Nur lesen"), READ_WRITE("Lesen und Schreiben"), ADMIN("Admin"),
    LEGACY_USER("Ohne Admin-Bestätigung"),
}

internal data class RepeaterStatus(
    val batteryMv: Int,
    val txQueue: Int,
    val noiseFloorDbm: Int,
    val lastRssiDbm: Int,
    val packetsReceived: Long,
    val packetsSent: Long,
    val txAirtimeSeconds: Long,
    val uptimeSeconds: Long,
    val sentFlood: Long,
    val sentDirect: Long,
    val receivedFlood: Long,
    val receivedDirect: Long,
    val errorFlags: Int,
    val lastSnrDb: Double,
    val directDuplicates: Int,
    val floodDuplicates: Int,
    val rxAirtimeSeconds: Long,
    val receiveErrors: Long,
)

internal object RepeaterAdmin {
    const val LOGIN_SUCCESS = 0x85
    const val LOGIN_FAILURE = 0x86
    const val STATUS_RESPONSE = 0x87
    private const val STATUS_SIZE = 56
    // Flood path-return replies may retain up to 15 bytes of AES zero padding.
    const val STATUS_MTU = 8 + STATUS_SIZE + 15 + 3

    fun validPassword(password: String): Boolean =
        password.encodeToByteArray().size <= 15 && '\u0000' !in password &&
            (password.isEmpty() || password.first() >= ' ')

    fun login(key: String, password: String): ByteArray? =
        if (validPassword(password)) RoomServer.login(key, password) else null

    fun statusRequest(key: String): ByteArray = byteArrayOf(27) + key.hexToByteArray()

    fun loginAccess(frame: ByteArray): RepeaterAccess? {
        val adminFlag = frame[1].toInt()
        if (adminFlag !in 0..1) return null
        if (frame.size < 13) return if (adminFlag == 1) RepeaterAccess.ADMIN else RepeaterAccess.LEGACY_USER
        val access = when (frame[12].toInt() and 3) {
            0 -> RepeaterAccess.GUEST
            1 -> RepeaterAccess.READ_ONLY
            2 -> RepeaterAccess.READ_WRITE
            else -> RepeaterAccess.ADMIN
        }
        return access.takeIf { (it == RepeaterAccess.ADMIN) == (adminFlag == 1) }
    }

    fun status(frame: ByteArray): RepeaterStatus? {
        val end = 8 + STATUS_SIZE
        if (frame.size !in end..(end + 15) || frame[1] != 0.toByte() ||
            (end until frame.size).any { frame[it] != 0.toByte() }
        ) return null
        val fields = ByteBuffer.wrap(frame, 8, STATUS_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        fun u16() = fields.short.toUShort().toInt()
        fun u32() = fields.int.toUInt().toLong()
        return RepeaterStatus(
            batteryMv = u16(), txQueue = u16(), noiseFloorDbm = fields.short.toInt(), lastRssiDbm = fields.short.toInt(),
            packetsReceived = u32(), packetsSent = u32(), txAirtimeSeconds = u32(), uptimeSeconds = u32(),
            sentFlood = u32(), sentDirect = u32(), receivedFlood = u32(), receivedDirect = u32(),
            errorFlags = u16(), lastSnrDb = fields.short / 4.0, directDuplicates = u16(), floodDuplicates = u16(),
            rxAirtimeSeconds = u32(), receiveErrors = u32(),
        )
    }
}

internal sealed interface RepeaterAdminReply {
    data class Login(val access: RepeaterAccess?) : RepeaterAdminReply
    data class Status(val status: RepeaterStatus, val receivedAtMs: Long) : RepeaterAdminReply
    data class Neighbours(val page: RepeaterNeighbourPage) : RepeaterAdminReply
    data class Cli(val output: Result<String?>) : RepeaterAdminReply
}

internal sealed interface RepeaterAdminRequest {
    data object Login : RepeaterAdminRequest
    data object Status : RepeaterAdminRequest
    data class Neighbours(val query: RepeaterNeighbourQuery) : RepeaterAdminRequest
    data class Cli(val prefix: String) : RepeaterAdminRequest
}

internal enum class RepeaterPathStep { SEND, INSTALL, RESET, UNCONFIRMED, CHANGED }

internal class RepeaterRouting(private val options: PrivateRetryOptions) {
    private val retry = PrivateRetry(options)
    private var resetForFlood = false
    private var expectedFlood: Boolean? = null
    val route: PrivateRoute? get() = options.activeRoute.takeUnless { retry.floodPhase }
    val attempt: Int get() = retry.attempt

    fun prepare(step: PrivateSendStep) {
        resetForFlood = step == PrivateSendStep.RESET_PATH
        if (resetForFlood) retry.pathReset()
        expectedFlood = when {
            retry.floodPhase -> true
            route != null || attempt > 0 -> false
            else -> null
        }
    }

    fun pathStep(signature: String?, appInstalled: Boolean, verifying: Boolean): RepeaterPathStep {
        val flood = signature == null
        val manual = route
        return when {
            verifying && signature != manual?.signature -> RepeaterPathStep.UNCONFIRMED
            manual != null && signature != manual.signature -> RepeaterPathStep.INSTALL
            resetForFlood && !flood -> RepeaterPathStep.RESET
            unexpectedRoute(flood) -> RepeaterPathStep.CHANGED
            manual == null && appInstalled ->
                if (expectedFlood == false) RepeaterPathStep.CHANGED else RepeaterPathStep.RESET
            else -> RepeaterPathStep.SEND
        }
    }

    fun confirmedPath(flood: Boolean) {
        expectedFlood = flood
    }

    fun unexpectedRoute(flood: Boolean): Boolean = expectedFlood?.let { it != flood } == true

    fun accepted(receipt: PrivateSendReceipt) = retry.receipt(receipt)

    fun next(): PrivateSendStep = retry.next()
}

/** Login and status pushes have a key prefix. Binary requests use the tag from SENT. */
internal class RepeaterAdminExchange(val key: String, private val request: RepeaterAdminRequest) {
    private var receipt: PrivateSendReceipt? = null
    private var received: RepeaterAdminReply? = null
    private val earlyNeighbourPages = mutableMapOf<Long, RepeaterNeighbourPage>()
    val result: RepeaterAdminReply? get() = received.takeIf { receipt != null }
    val sentViaFlood: Boolean get() = receipt?.flood == true

    fun receiveCli(frame: ByteArray, mayBeTruncated: Boolean) {
        if (request !is RepeaterAdminRequest.Cli || received != null) return
        val output = QueuedMessage.cliReply(frame, key, request.prefix, mayBeTruncated) ?: return
        received = RepeaterAdminReply.Cli(output)
    }

    fun receive(frame: ByteArray, receivedAtMs: Long) {
        if (received != null || request is RepeaterAdminRequest.Cli) return
        if (request is RepeaterAdminRequest.Neighbours) {
            val (tag, page) = request.query.response(frame, receivedAtMs) ?: return
            val sent = receipt
            if (sent == null) {
                if (earlyNeighbourPages.size < 8) earlyNeighbourPages.putIfAbsent(tag, page)
            } else if (tag == sent.token) {
                received = RepeaterAdminReply.Neighbours(page)
            }
            return
        }
        if (frame.size < 8 || frame.toHexString(2, 8, HexFormat.UpperCase) != key.take(12)) return
        received = when (frame[0].toInt() and 0xff) {
            RepeaterAdmin.LOGIN_SUCCESS -> if (request == RepeaterAdminRequest.Login && frame.size in setOf(8, 12, 13, 14)) {
                RepeaterAdmin.loginAccess(frame)?.let { RepeaterAdminReply.Login(it) }
            } else null
            RepeaterAdmin.LOGIN_FAILURE -> if (request == RepeaterAdminRequest.Login && frame.size == 8 && frame[1] == 0.toByte()) {
                RepeaterAdminReply.Login(null)
            } else null
            RepeaterAdmin.STATUS_RESPONSE -> if (request == RepeaterAdminRequest.Status) {
                RepeaterAdmin.status(frame)?.let { RepeaterAdminReply.Status(it, receivedAtMs) }
            } else null
            else -> null
        }
    }

    fun accept(frame: ByteArray): PrivateSendReceipt? {
        val sent = PrivateSendReceipt.decode(frame) ?: return null
        if (sent.estimateMs !in 0..600_000 || (request is RepeaterAdminRequest.Cli && sent.token != 0L) ||
            (request == RepeaterAdminRequest.Login && frame.toHexString(2, 6, HexFormat.UpperCase) != key.take(8))
        ) return null
        receipt = sent
        earlyNeighbourPages[sent.token]?.let { received = RepeaterAdminReply.Neighbours(it) }
        earlyNeighbourPages.clear()
        return sent
    }
}
