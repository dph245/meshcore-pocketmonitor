package de.meshcore.pocketmonitor.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import kotlin.math.roundToInt

internal enum class ContactCategory(val label: String, val type: Int) {
    CHAT("Chat", 1),
    REPEATER("Repeater", CompanionContact.TYPE_REPEATER),
    ROOMSERVER("Roomserver", CompanionContact.TYPE_ROOM_SERVER),
    OTHER("Weitere", 0);

    fun contains(contact: CompanionContact): Boolean = when (this) {
        OTHER -> contact.type !in 1..3
        else -> contact.type == type
    }
}

internal sealed interface CompanionAction {
    data class SetScope(val name: String) : CompanionAction
    data class SendAdvert(val flood: Boolean) : CompanionAction
    data class SetPosition(val position: CompanionPosition) : CompanionAction
    data object ReadLocationSettings : CompanionAction
    data object ReadTraceRadio : CompanionAction
    data object ReadRadioSettings : CompanionAction
    sealed interface SetOtherParam : CompanionAction {
        val enabled: Boolean
    }
    data class SetAdvertLocation(override val enabled: Boolean) : SetOtherParam
    data class SetMultiAcks(override val enabled: Boolean) : SetOtherParam
    data class SetAutoAddAll(override val enabled: Boolean) : SetOtherParam
    data class SetPathHashWidth(val bytes: Int) : CompanionAction
    data class SetGpsEnabled(val enabled: Boolean) : CompanionAction
    sealed interface ReadAnonInfo : CompanionAction {
        val key: String
        val info: DiscoverInfo
    }
    data class ReadDiscoverInfo(val runTag: UInt, override val key: String, override val info: DiscoverInfo) : ReadAnonInfo
    data class ReadContactInfo(override val key: String, override val info: DiscoverInfo) : ReadAnonInfo
    data class AddContact(val key: String, val name: String, val category: ContactCategory, val discovered: Boolean = false) : CompanionAction
    data class RemoveContact(val key: String) : CompanionAction
    data class SetContactFavorite(val key: String, val favorite: Boolean) : CompanionAction
    data object ReadContactSettings : CompanionAction
    sealed interface EditAutoAddConfig : CompanionAction
    data class SetOverwriteOldest(val enabled: Boolean) : EditAutoAddConfig
    data class SetAutoAddType(val type: AutoAddContactType, val enabled: Boolean) : EditAutoAddConfig
    data class SetAutoAddMaxHops(val maxHops: Int?) : EditAutoAddConfig
    sealed interface EditChannel : CompanionAction {
        data class Add(val channel: NewChannel) : EditChannel
        data class Remove(val channel: ChannelReference) : EditChannel
    }
    class LoginRoom(val key: String, val command: ByteArray, val authenticated: (() -> Unit)? = null) : CompanionAction
    sealed interface Repeater : CompanionAction {
        val key: String
        val options: PrivateRetryOptions
        class Login(override val key: String, val command: ByteArray, override val options: PrivateRetryOptions) : Repeater
        data class ReadStatus(override val key: String, override val options: PrivateRetryOptions) : Repeater
        data class ReadNeighbours(
            override val key: String, val offset: Int, override val options: PrivateRetryOptions,
        ) : Repeater
        class RunCli(override val key: String, val text: String, routing: PrivateRetryOptions) : Repeater {
            override val options = routing.copy(pathAttempts = 1, floodAttempts = 1, resetPathForFlood = false)
        }
    }
    data class LogoutRoom(val key: String) : CompanionAction
    data class ReadRoomClock(val key: String) : CompanionAction
    data class ResetPrivatePath(val key: String) : CompanionAction
    data class RunCli(val text: String) : CompanionAction
    data object Reboot : CompanionAction
}

internal data class CompanionOtherParams(
    val advertLocationPolicy: Byte,
    val telemetry: Byte,
    val manualAddContacts: Byte,
    val multiAcks: Boolean?,
) {
    val advertLocationEnabled: Boolean get() = advertLocationPolicy != 0.toByte()
    val autoAddAll: Boolean get() = (manualAddContacts.toInt() and FILTER_CONTACT_TYPES) == 0
}

internal enum class AutoAddContactType(val label: String, val flag: Int) {
    CHAT("Chat", 0x02), REPEATER("Repeater", 0x04), ROOM_SERVER("Roomserver", 0x08), SENSOR("Sensoren", 0x10),
}

internal data class CompanionAutoAddConfig(val mask: Int, val wireHopLimit: Int?) {
    val overwriteOldest: Boolean get() = (mask and OVERWRITE_OLDEST) != 0
    val maxHops: Int? get() = wireHopLimit?.takeIf { it > 0 }?.minus(1)

    fun includes(type: AutoAddContactType): Boolean = (mask and type.flag) != 0

    fun withChange(action: CompanionAction.EditAutoAddConfig): CompanionAutoAddConfig? = when (action) {
        is CompanionAction.SetOverwriteOldest -> copy(mask = setFlag(mask, OVERWRITE_OLDEST, action.enabled))
        is CompanionAction.SetAutoAddType -> copy(mask = setFlag(mask, action.type.flag, action.enabled))
        is CompanionAction.SetAutoAddMaxHops -> {
            val hops = action.maxHops
            if (wireHopLimit == null || (hops != null && hops !in 0..CompanionManagement.MAX_AUTO_ADD_HOPS)) null
            else copy(wireHopLimit = if (hops == null) 0 else hops + 1)
        }
    }
}

private const val FILTER_CONTACT_TYPES = 0x01
private const val OVERWRITE_OLDEST = 0x01

private fun setFlag(value: Int, flag: Int, enabled: Boolean): Int =
    if (enabled) value or flag else value and flag.inv()

internal enum class CompanionGps { UNKNOWN, UNAVAILABLE, DISABLED, ENABLED }

internal data class CompanionPosition(val latitudeE6: Int, val longitudeE6: Int) {
    init {
        require(latitudeE6 in -90_000_000..90_000_000 && longitudeE6 in -180_000_000..180_000_000)
    }

    companion object {
        val ZERO = CompanionPosition(0, 0)
        private val decimal = Regex("[+-]?(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)")

        fun parse(latitude: String, longitude: String): CompanionPosition? {
            val lat = decimalDegrees(latitude) ?: return null
            val lon = decimalDegrees(longitude) ?: return null
            return fromDegrees(lat, lon)
        }

        fun fromDegrees(latitude: Double, longitude: Double): CompanionPosition? {
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
            return CompanionPosition((latitude * 1e6).roundToInt(), (longitude * 1e6).roundToInt())
        }

        private fun decimalDegrees(input: String): Double? =
            input.trim().takeIf(decimal::matches)?.replace(',', '.')?.toDoubleOrNull()
    }
}

internal object CompanionManagement {
    const val CLI_MIN_VERSION = 14
    const val CLI_REPLY = 0x1d
    const val LOCATION_PARAMS_MIN_VERSION = 5
    const val MULTI_ACKS_MIN_VERSION = 7
    const val AUTO_ADD_MIN_VERSION = 8
    const val MAX_AUTO_ADD_HOPS = 63
    const val OTHER_PARAMS_INFO_SIZE = 58
    const val PATH_HASH_INFO_SIZE = 82
    const val CUSTOM_VARS = 0x15
    const val SCOPE_INPUT_ERROR = "Scope einschließlich # höchstens 30 UTF-8-Bytes, ohne Leer- oder Steuerzeichen."
    const val CONTACT_INPUT_ERROR = "Name mit 1–31 UTF-8-Bytes und öffentlicher Schlüssel mit 64 Hex-Zeichen erforderlich."
    private const val SET_SCOPE: Byte = 0x3f
    private const val SEND_ADVERT: Byte = 0x07
    private const val SET_POSITION: Byte = 0x0e
    private const val SET_OTHER_PARAMS: Byte = 0x26
    private const val SET_PATH_HASH_MODE: Byte = 0x3d
    const val GET_CUSTOM_VARS: Byte = 0x28
    private const val SET_CUSTOM_VAR: Byte = 0x29
    private const val ADD_CONTACT: Byte = 0x09
    private const val REMOVE_CONTACT: Byte = 0x0f
    internal const val GET_AUTO_ADD_CONFIG: Byte = 59
    internal const val AUTO_ADD_CONFIG = 25
    private const val SET_AUTO_ADD_CONFIG: Byte = 58
    private const val REBOOT: Byte = 0x13
    private const val RUN_CLI: Byte = 0x42
    private val publicKeyPattern = Regex("[0-9a-fA-F]{64}")

    fun advertCommand(flood: Boolean): ByteArray = byteArrayOf(SEND_ADVERT, if (flood) 1 else 0)

    fun rebootCommand(): ByteArray = byteArrayOf(REBOOT) + "reboot".encodeToByteArray()

    fun positionCommand(position: CompanionPosition): ByteArray =
        ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN).put(SET_POSITION)
            .putInt(position.latitudeE6).putInt(position.longitudeE6).array()

    fun selfPosition(frame: ByteArray): CompanionPosition? {
        if (frame.size < 44 || frame[0].toInt() != CompanionProtocol.Command.APP_START.expectedReply) return null
        // SELF_INFO carries two signed microdegree fields after the 32-byte public key.
        val fields = ByteBuffer.wrap(frame, 36, 8).order(ByteOrder.LITTLE_ENDIAN)
        val latitude = fields.int
        val longitude = fields.int
        if (latitude !in -90_000_000..90_000_000 || longitude !in -180_000_000..180_000_000) return null
        return CompanionPosition(latitude, longitude)
    }

    fun otherParams(frame: ByteArray): CompanionOtherParams? {
        if (frame.size < OTHER_PARAMS_INFO_SIZE || frame[0].toInt() != CompanionProtocol.Command.APP_START.expectedReply) {
            return null
        }
        val multiAcks = when (frame[44].toInt()) {
            0 -> false
            1 -> true
            else -> null
        }
        return CompanionOtherParams(frame[45], frame[46], frame[47], multiAcks)
    }

    // The trailing Multi-ACK byte is optional. Omitting it leaves that setting untouched.
    fun otherParamCommand(current: CompanionOtherParams, action: CompanionAction.SetOtherParam): ByteArray =
        when (action) {
            is CompanionAction.SetAdvertLocation ->
                byteArrayOf(SET_OTHER_PARAMS, current.manualAddContacts, current.telemetry, if (action.enabled) 1 else 0)
            is CompanionAction.SetMultiAcks ->
                byteArrayOf(SET_OTHER_PARAMS, current.manualAddContacts, current.telemetry,
                    current.advertLocationPolicy, if (action.enabled) 1 else 0)
            is CompanionAction.SetAutoAddAll -> byteArrayOf(
                SET_OTHER_PARAMS, setFlag(current.manualAddContacts.toInt(), FILTER_CONTACT_TYPES, !action.enabled).toByte(),
            )
        }

    fun pathHashWidth(frame: ByteArray): Int? {
        if (frame.size < PATH_HASH_INFO_SIZE || frame[0].toInt() != CompanionProtocol.Command.DEVICE_QUERY.expectedReply ||
            (frame[1].toInt() and 0xff) < PrivateRoute.MULTIBYTE_MIN_VERSION
        ) return null
        return frame[81].toInt().takeIf { it in 0..2 }?.plus(1)
    }

    fun pathHashCommand(bytes: Int): ByteArray? =
        bytes.takeIf { it in 1..3 }?.let { byteArrayOf(SET_PATH_HASH_MODE, 0, (it - 1).toByte()) }

    fun gpsCommand(enabled: Boolean): ByteArray =
        byteArrayOf(SET_CUSTOM_VAR) + (if (enabled) "gps:1" else "gps:0").encodeToByteArray()

    fun gpsSetting(frame: ByteArray): CompanionGps {
        if (frame.firstOrNull()?.toInt() != CUSTOM_VARS) return CompanionGps.UNKNOWN
        val matches = frame.decodeToString(startIndex = 1).split(',').filter { it.substringBefore(':') == "gps" }
        return when {
            matches.isEmpty() -> CompanionGps.UNAVAILABLE
            matches.size != 1 -> CompanionGps.UNKNOWN
            matches.single() == "gps:1" -> CompanionGps.ENABLED
            matches.single() == "gps:0" -> CompanionGps.DISABLED
            else -> CompanionGps.UNKNOWN
        }
    }

    fun scopeCommand(input: String): ByteArray? {
        if (input.isBlank()) return byteArrayOf(SET_SCOPE)
        val name = namedScope(input) ?: return null
        val bytes = name.encodeToByteArray()
        return byteArrayOf(SET_SCOPE) + bytes.copyOf(31) + FloodScope.namedKey(name)
    }

    fun namedScope(input: String): String? {
        val trimmed = input.trim()
        val name = if (trimmed.startsWith('#')) trimmed else "#$trimmed"
        if (name.length < 2 || name.any(Char::isWhitespace) || textBytes(name, 30) == null) return null
        return name
    }

    fun scopeMatches(command: ByteArray, frame: ByteArray): Boolean =
        if (command.size == 1) {
            frame.contentEquals(byteArrayOf(ChannelQuery.DEFAULT_FLOOD_SCOPE.toByte()))
        } else {
            // Firmware may leave bytes after the name's NUL unchanged.
            val end = command.indexOf(0.toByte())
            ChannelQuery.defaultScope(frame) != null &&
                command.copyOfRange(1, end + 1).contentEquals(frame.copyOfRange(1, end + 1)) &&
                command.copyOfRange(32, 48).contentEquals(frame.copyOfRange(32, 48))
        }

    fun addContact(action: CompanionAction.AddContact): ByteArray? {
        val key = publicKey(action.key) ?: return null
        val name = textBytes(action.name.trim(), 31) ?: return null
        if (action.category == ContactCategory.OTHER) return null
        // MyMesh::updateContactFromFrame. No learned path (0xff). Omit lastmod
        // so the Companion assigns its own timestamp.
        return ByteArray(144).apply {
            this[0] = ADD_CONTACT
            key.copyInto(this, 1)
            this[33] = action.category.type.toByte()
            this[35] = if (action.discovered) 0 else 0xff.toByte()
            name.copyInto(this, 100)
        }
    }

    fun removeContact(key: String): ByteArray? = publicKey(key)?.let { byteArrayOf(REMOVE_CONTACT) + it }

    fun setContactFavorite(frame: ByteArray, key: String, favorite: Boolean): ByteArray? {
        val contact = CompanionContact.decode(frame) ?: return null
        if (frame[0].toInt() != CompanionProtocol.CONTACT || contact.publicKey != key) return null
        val flag = CompanionContact.FAVORITE_FLAG
        return frame.copyOf().apply {
            this[0] = ADD_CONTACT
            this[34] = (if (favorite) contact.flags or flag else contact.flags and flag.inv()).toByte()
        }
    }

    // Earlier firmware returns only the mask. The optional third byte encodes 0 = unlimited, 1 = direct.
    fun autoAddConfig(frame: ByteArray): CompanionAutoAddConfig? {
        if (frame.size < 2 || frame[0].toInt() != AUTO_ADD_CONFIG) return null
        val hopLimit = frame.getOrNull(2)?.toInt()?.and(0xff)?.takeIf { it in 0..(MAX_AUTO_ADD_HOPS + 1) }
        return CompanionAutoAddConfig(frame[1].toInt() and 0xff, hopLimit)
    }

    fun autoAddCommand(config: CompanionAutoAddConfig, includeHopLimit: Boolean): ByteArray {
        val command = byteArrayOf(SET_AUTO_ADD_CONFIG, config.mask.toByte())
        return if (includeHopLimit) command + checkNotNull(config.wireHopLimit).toByte() else command
    }

    fun cliTextLimit(mtu: Int): Int = minOf(160, mtu - 7)

    fun cliCommand(input: String, prefix: String, maxBytes: Int): ByteArray? {
        if (input.any(Char::isISOControl)) return null
        val bytes = textBytes(input.trim().padEnd(2), maxBytes) ?: return null
        return byteArrayOf(RUN_CLI) + prefix.encodeToByteArray() + bytes
    }

    fun cliRead(command: ByteArray, prefix: String) = CompanionRead(command, CLI_REPLY) {
        cliReply(it, prefix) != null
    }

    fun cliReply(frame: ByteArray, prefix: String): String? {
        if (frame.firstOrNull() != CLI_REPLY.toByte()) return null
        val text = frame.decodeToString(startIndex = 1)
        return text.takeIf { it.startsWith(prefix) }?.substring(prefix.length)
    }

    private fun publicKey(input: String): ByteArray? =
        input.trim().takeIf(publicKeyPattern::matches)?.hexToByteArray()

    private fun textBytes(input: String, limit: Int): ByteArray? {
        if (input.isBlank() || input.any(Char::isISOControl)) return null
        return try {
            input.encodeToByteArray(throwOnInvalidSequence = true).takeIf { it.size <= limit }
        } catch (_: CharacterCodingException) {
            null
        }
    }
}
