package de.meshcore.pocketmonitor.protocol

internal enum class GpsQuery(val command: String) {
    DIAG("gps diag"), STATE("get gps"), STATUS("gps"), FIX("gps fix"),
    STATS("gps fix_stats"), MODULE("get gps diag"), DUTY("get gps duty"),
    PERIOD("gps period"), STANDBY("get gps standby"), FIRST("gps firstfix"),
    QUALITY("gps quality"), SKY("gps sky");

    // Some firmware accepts every "gps ..." as the bare status command.
    fun accepts(reply: String): Boolean {
        val text = reply.trim().removePrefix(">").trim()
        return when (this) {
            SKY -> return GpsSky.header(reply) != null
            QUALITY -> return GpsSky.quality(reply) != null
            DIAG -> Regex("""(?:req:[01] )?en:[01]\b.*\bsat:\d+ fix:[01]\b.*""")
            STATE -> Regex("""off|on state=\w+ sats=\d+ .*""")
            STATUS -> Regex("""(?:on, (?:active|waiting|inactive|deactivated), .+|off(?:, .+)?)""")
            FIX -> Regex("""(?:No fix(?:, acq \d+[smh])?|Fix .*\(\d+ sat\).*: -?\d+\.\d+, -?\d+\.\d+)""")
            STATS -> Regex("""ttf:(?:-|\d+[smh])/(?:-|\d+[smh]) ok:\d+ miss:\d+""")
            MODULE -> Regex("""diag=(on|off) cfg=\S+.*""")
            DUTY -> Regex("""\d+|always on \(0\)""")
            PERIOD -> Regex("""\d+(?: \(continuous\))?""")
            FIRST -> Regex("""\d+(?: \(no limit\))?""")
            STANDBY -> Regex("""\d+""")
        }.matches(text)
    }
}

internal fun gpsSeconds(value: String): Long? {
    val unit = when (value.lastOrNull()) {
        's' -> 1
        'm' -> 60
        'h' -> 3600
        else -> return null
    }
    return value.dropLast(1).toUIntOrNull()?.toLong()?.times(unit)
}

internal class GpsSnapshot(val raw: Map<GpsQuery, String>, val satellites: List<SkySatellite>? = null) {
    val sky = raw[GpsQuery.SKY]?.let(GpsSky::header)
    val quality = raw[GpsQuery.QUALITY]?.let(GpsSky::quality)
    val supported = raw.filter { (q, text) -> q.accepts(text) }.keys
    private fun text(q: GpsQuery) = raw[q]?.takeIf { q in supported }?.trim()?.removePrefix(">")?.trim().orEmpty()
    private fun fields(q: GpsQuery) = Regex("""(?:^|\s)(\w+)[:=](\S+)""").findAll(text(q))
        .associate { it.groupValues[1] to it.groupValues[2] }
    private val diag = fields(GpsQuery.DIAG)
    private val state = fields(GpsQuery.STATE)
    private val stats = fields(GpsQuery.STATS)
    private val module = fields(GpsQuery.MODULE)
    private val status = text(GpsQuery.STATUS)
    private val fix = text(GpsQuery.FIX)
    private fun number(value: String?) = value?.toUIntOrNull()?.toLong()
    private fun age(value: String?) = if (value == "never") "noch nie" else number(value)?.let { "$it ms" }
    private fun duration(value: String) = gpsSeconds(value)?.let { "$it s" }
    private fun setting(q: GpsQuery) = number(text(q).substringBefore(' '))
    private val standby = state["state"] == "standby" || status.startsWith("on, waiting")
    private val requested = diag["req"] ?: when {
        status.startsWith("off") || text(GpsQuery.STATE) == "off" -> "0"
        status.startsWith("on") || state.isNotEmpty() -> "1"
        else -> null
    }
    val sats = (diag["sat"] ?: state["sats"] ?: Regex("""(\d+) sats""").find(status)?.groupValues?.get(1))
        ?.toIntOrNull()?.takeIf { it in 0..255 }
    val ttff = gpsSeconds(stats["ttf"].orEmpty().substringBefore('/'))
    val hasReceiver = sky != null || quality != null || listOf(GpsQuery.DIAG, GpsQuery.STATE, GpsQuery.STATUS, GpsQuery.FIX, GpsQuery.STATS)
        .any { it in supported }
    val systems = Regex("""G(\d+)/R(\d+)/E(\d+)/B(\d+)/\?(\d+)""").matchEntire(module["sys"].orEmpty())
        ?.groupValues?.drop(1)?.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
        ?.takeIf { it.size == 5 }?.let { listOf("GPS","GLONASS","Galileo","BeiDou","Weitere").zip(it) }.orEmpty()
    val liveFix: Boolean? = when {
        standby || requested == "0" -> null
        fix.isNotEmpty() -> fix.startsWith("Fix (")
        diag["fix"] != null -> diag["fix"] == "1"
        "no fix" in status -> false
        ", fix," in status -> true
        else -> null
    }
    val overview = buildMap {
        requested?.let { put("GPS angefordert", if (it == "1") "Ja" else "Nein") }
        when {
            standby -> put("Betrieb", "Standby")
            requested == "0" -> put("Betrieb", "Aus")
            state["state"] == "acquiring" || status.startsWith("on, active") -> put("Betrieb", "Suche aktiv")
            diag["en"] != null -> put("Empfänger", if (diag["en"] == "1") "Aktiv" else "Inaktiv")
        }
        sats?.let { put("Satelliten", it.toString()) }
        when {
            fix.startsWith("Fix (") -> put("Fix", "Aktuell")
            fix.startsWith("Fix ") -> put("Fix", "Letzte bekannte Position")
            fix.startsWith("No fix") || diag["fix"] == "0" || "no fix" in status -> put("Fix", "Keiner")
            standby && diag["fix"] == "1" -> put("Fix", "Letzte bekannte Position")
            diag["fix"] == "1" || ", fix," in status -> put("Fix", "Gültig laut Empfänger")
        }
        (age(diag["fa"]) ?: duration(state["fix"].orEmpty()))?.let { put("Alter des Fixes", it) }
        duration(state["next"].orEmpty())?.let { put("Nächste Suche in", it) }
        duration(fix.substringAfter("acq ", "").substringBefore(':'))?.let { put("Suchdauer", it) }
        if (": " in fix) put("Letzte Position", fix.substringAfter(": "))
        else if ("lat" in state && "lon" in state) put("Letzte Position", "${state["lat"]}, ${state["lon"]}")
    }
    val details = buildMap {
        ttff?.let { put("Letzte Fixdauer", "$it s") }
        duration(stats["ttf"].orEmpty().substringAfter('/'))?.let { put("Längste Fixdauer", it) }
        stats["ok"]?.let { put("Erfolge in Folge", it) }
        stats["miss"]?.let { put("Fehlversuche in Folge", it) }
        val period = setting(GpsQuery.DUTY) ?: setting(GpsQuery.PERIOD)
            ?: 0L.takeIf { text(GpsQuery.DUTY).startsWith("always") }
        period?.let { put("Suchintervall", if (it == 0L) "Dauerbetrieb" else "$it s") }
        setting(GpsQuery.STANDBY)?.let { put("Standby-Grenze", "$it s") }
        setting(GpsQuery.FIRST)?.let { put("Erster Fix · Zeitlimit", if (it == 0L) "Unbegrenzt" else "$it s") }
        for ((key, label) in mapOf("ub" to "UART-Bytes", "ok" to "NMEA gültig", "bad" to "NMEA Prüfsummenfehler",
            "bc" to "Starts", "sc" to "Stopps", "ra" to "Konfiguration wiederholt")) {
            number(diag[key])?.let { put(label, it.toString()) }
        }
        age(diag["ua"])?.let { put("Letzte UART-Daten", it) }
        age(diag["na"])?.let { put("Letzter NMEA-Satz", it) }
        for ((key, label) in mapOf("cfg" to "Konfigurationsweg", "age" to "Konfiguration vor",
            "mod" to "GPS-Modul", "rx" to "Modul RX", "sent" to "Gesendet",
            "sys_ret" to "GNSS-Ergebnis", "rate_ret" to "Taktrate · Ergebnis")) {
            module[key]?.let { put(label, if (it == "never-run") "Noch nicht ausgeführt" else it) }
        }
    }
    val hint = when {
        !hasReceiver -> "Keine unterstützte GPS-Antwort. Empfänger und Firmware prüfen."
        requested == "0" -> "GPS ist ausgeschaltet."
        standby -> "Der Empfänger pausiert zwischen den Suchläufen."
        diag["en"] == "1" && (diag["ua"] == "never" || (number(diag["ua"]) ?: 0) > 10000) ->
            "Keine aktuellen UART-Daten. Empfang am GPS-Anschluss prüfen."
        number(diag["ok"]) == 0L && (number(diag["bad"]) ?: 0) > 0 -> "Bisher nur fehlerhafte NMEA-Prüfsummen."
        (number(stats["miss"]) ?: 0) >= 2 -> "Mehrere Suchläufe ohne Fix. Freie Sicht zum Himmel prüfen."
        diag["fix"] == "0" && diag["en"] == "1" -> "Noch kein Fix. Freie Sicht zum Himmel hilft beim Empfang."
        else -> null
    }
}
