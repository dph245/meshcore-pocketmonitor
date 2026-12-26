package de.meshcore.pocketmonitor.protocol

/** One serialized ANON REQ detail request. Only the path field (length + 64 bytes)
 * is carried across writes. All other fields come from the latest contact read.
 */
internal class DiscoverPath(val key: String, private val requireRepeater: Boolean = false) {
    constructor(request: CompanionAction.ReadAnonInfo) : this(request.key, request is CompanionAction.ReadContactInfo)

    enum class Step { READ, SET, CHECK, RADIO, RESTORE_READ, RESTORE_WRITE, RESTORE_CHECK, DONE }
    var step = Step.READ
        private set
    var original: String? = null
        private set
    var output: String? = null
        private set
    var failure: String? = null
        private set
    val restoring get() = step in Step.RESTORE_READ..Step.RESTORE_CHECK

    sealed interface Next {
        data object Read : Next
        data class Write(val bytes: ByteArray) : Next
        data object Send : Next
        data class Stop(val error: String, val uncertain: Boolean = false) : Next
        data object Restored : Next
    }

    private fun send(): Next {
        step = Step.RADIO
        return Next.Send
    }

    fun beginRestore(result: String?, error: String?): Boolean {
        if (original == null || restoring || step == Step.DONE) return false
        output = result
        failure = error
        step = Step.RESTORE_READ
        return true
    }

    fun advance(frame: ByteArray, saved: String? = null): Next {
        if (step == Step.SET || step == Step.RESTORE_WRITE) {
            if (!frame.contentEquals(byteArrayOf(0))) {
                val rejected = frame.firstOrNull()?.toInt() in listOf(CompanionProtocol.ERROR, CompanionProtocol.DISABLED)
                return Next.Stop("Pfadänderung nicht bestätigt.", !rejected)
            }
            step = if (step == Step.SET) Step.CHECK else Step.RESTORE_CHECK
            return Next.Read
        }
        if (step == Step.READ && frame.contentEquals(byteArrayOf(1, 2))) {
            if (saved == null) return if (requireRepeater) Next.Stop("Repeater nicht mehr im Kontaktbuch.") else send()
            step = Step.DONE
            return Next.Stop("Kontakt nicht mehr vorhanden. Pfadsicherung verworfen. Bitte erneut abrufen.")
        }
        val contact = CompanionContact.decode(frame)?.takeIf {
            frame[0].toInt() == CompanionProtocol.CONTACT && it.publicKey == key
        } ?: return Next.Stop("Kontaktprüfung fehlgeschlagen.")
        val path = PrivateSend.outgoingPath(contact)
        val zero = path?.prefixes?.isEmpty() == true
        if (!requireRepeater && step == Step.READ && saved == null && contact.type == 0 && zero) return send()
        if (contact.type != CompanionContact.TYPE_REPEATER) return Next.Stop("Kein passender Repeater-Kontakt.")
        if (path == null && contact.outPathLength != PrivateSend.UNKNOWN_PATH) return Next.Stop("Ungültiger Kontaktpfad.")
        val current = frame.toHexString(35, 100)
        when (step) {
            Step.READ -> {
                if (saved != null) {
                    if (!saved.matches(Regex("[0-9a-f]{130}"))) return Next.Stop("Ungültige Pfadsicherung.")
                    original = saved
                    failure = "Unterbrochene Pfadänderung geprüft. Bitte erneut abrufen."
                    step = Step.RESTORE_READ
                } else {
                    if (zero) return send()
                    original = current
                    step = Step.SET
                    return Next.Write(frame.copyOf().apply {
                        this[0] = 9
                        fill(0, 35, 100)
                    })
                }
            }
            Step.CHECK -> return if (zero) send() else Next.Stop("Zero-Hop-Pfad nicht bestätigt.")
            Step.RESTORE_READ, Step.RESTORE_CHECK -> Unit
            else -> return Next.Stop("Unerwartete Pfadantwort.")
        }
        // Unused path bytes can be normalized by the firmware.
        val used = 2 + (path?.prefixes?.joinToString("")?.length ?: 0)
        if (current.take(used) == original?.take(used)) {
            step = Step.DONE
            return Next.Restored
        }
        if (step == Step.RESTORE_CHECK) return Next.Stop("Zurückgelesener Pfad weicht ab.")
        if (!zero) {
            step = Step.DONE
            return Next.Stop("Kontaktpfad inzwischen geändert. Neuer Pfad bleibt erhalten.")
        }
        step = Step.RESTORE_WRITE
        return Next.Write(frame.copyOf().apply {
            this[0] = 9
            checkNotNull(original).hexToByteArray().copyInto(this, 35)
        })
    }
}

internal fun CompanionAction.AddContact.matchesDiscovered(contact: CompanionContact?): Boolean =
    contact != null && contact.publicKey == key && contact.type == ContactCategory.REPEATER.type &&
        contact.name == name.trim() && PrivateSend.outgoingPath(contact)?.prefixes?.isEmpty() == true

internal fun discoverSaveError(byKey: Boolean, listed: Boolean?): String? {
    if (byKey && listed == true) return null
    val keyStatus = if (byKey) "bestätigt" else "nicht bestätigt"
    val listStatus = when (listed) {
        true -> "bestätigt"
        false -> "kein passender Eintrag"
        null -> "Abruf fehlgeschlagen"
    }
    return "Companion-OK erhalten. Schlüsselabfrage: $keyStatus. Kontaktliste: $listStatus."
}

/** Called only after a complete list did not contain this key. */
internal fun CompanionAction.AddContact.canWriteDiscovered(frame: ByteArray): Boolean {
    if (!discovered || category != ContactCategory.REPEATER || key.all { it == '0' }) return false
    if (frame.contentEquals(byteArrayOf(CompanionProtocol.ERROR.toByte(), 2))) return true
    if (frame.firstOrNull()?.toInt() != CompanionProtocol.CONTACT) return false
    val current = CompanionContact.decode(frame) ?: return false
    return current.publicKey == key && current.type == 0
}
