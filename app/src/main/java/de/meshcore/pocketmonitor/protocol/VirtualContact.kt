package de.meshcore.pocketmonitor.protocol

internal object VirtualContact {
    fun supported(firmware: String?): Boolean {
        val version = firmware?.substringBefore('+') ?: return false
        return version.endsWith("-zinkcore", true) || version.endsWith("-zephcore", true)
    }

    // Display and ordering only. There is no authenticated vContact flag.
    fun key(firmware: String?, self: ByteArray?, contacts: List<CompanionContact>): String? {
        if (!supported(firmware) || self == null || self.isEmpty()) return null
        val expected = "v" + self.decodeToString(0, minOf(30, self.size))
        return contacts.singleOrNull {
            it.type == 1 && it.name == expected && it.outPathLength == 0 &&
                it.latitude == 0.0 && it.longitude == 0.0 &&
                it.lastAdvertSeconds > 0 && it.lastAdvertSeconds == it.lastModifiedSeconds
        }?.takeIf { it == contacts.last() }?.publicKey
    }

    fun correction(reply: ByteArray, seconds: Long): ByteArray? {
        val clock = RoomServer.clock(reply) ?: return null
        if (clock == seconds || seconds !in 1..UInt.MAX_VALUE.toLong()) return null
        return byteArrayOf(6) + GroupSend.timestamp(seconds)
    }
}
