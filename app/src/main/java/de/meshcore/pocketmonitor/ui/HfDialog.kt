package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import de.meshcore.pocketmonitor.ble.ManagementStatus
import de.meshcore.pocketmonitor.protocol.*
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

@Composable
internal fun HfProbe(session: String, model: MonitorViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(session, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.readHf(session, refresh = false)
        }
    }
}

@Composable
internal fun HfDialog(status: ManagementStatus, model: MonitorViewModel, close: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var auto by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var request by remember { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status.session, lifecycle, request) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            running = true
            try {
                model.readHf(status.session, refresh = true)
            } finally {
                running = false
            }
        }
    }
    LaunchedEffect(auto, lifecycle, status.available) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var ticks = 0
            while (true) {
                now = System.currentTimeMillis()
                delay(1_000)
                if (++ticks % 60 == 0 && auto && !running && status.available) request++
            }
        }
    }
    val clock = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("HF-Diagnose", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = close) { Text("Schließen") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    OutlinedButton(onClick = { request++ }, enabled = !running && status.available) {
                        Text(if (running) "Abruf läuft …" else "Aktualisieren")
                    }
                    Switch(checked = auto, onCheckedChange = { auto = it }, enabled = status.available,
                        modifier = Modifier.semantics { contentDescription = "Alle 60 Sekunden aktualisieren" })
                    Text("Auto · 60 s")
                }
                if (!status.available) Text("Befehlsstatus unklar. Companion erneut verbinden.",
                    color = MaterialTheme.colorScheme.error)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val last = status.hf.values.maxOfOrNull { it.time }
                    if (last != null) Text("Zuletzt erfolgreich · ${clock.format(Date(last))}")
                    for (query in listOf(HfQuery.LBT, HfQuery.CEILING, HfQuery.CAD)) {
                        val sample = status.hf[query] ?: continue
                        if (!status.available || sample.stale(maxOf(now, sample.time))) {
                            Text("${query.command} · veraltet · ${clock.format(Date(sample.time))}",
                                color = MaterialTheme.colorScheme.error)
                        }
                        when (val reading = sample.reading) {
                            is LbtReading -> LbtSection(reading)
                            is CeilingReading -> Text("CAD-Ceiling · ${reading.value}")
                            is CadReading -> CadSection(reading)
                        }
                    }
                }
            }
        }
    }
}

private fun Int?.percent() = this?.let { "$it %" } ?: "–"

@Composable
private fun RateBar(value: Int?) {
    if (value != null) LinearProgressIndicator(progress = { value / 100f }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun LbtSection(data: LbtReading) {
    val c = data.counts
    Text("Listen Before Talk", style = MaterialTheme.typography.titleMedium)
    Text("CAD frei · ${c["clr"]}    Busy · ${c["busy"]} (${data.busyPercent.percent()})")
    RateBar(data.busyPercent)
    Text("Anteil an CAD-Versuchen, keine zeitliche Kanalauslastung.", style = MaterialTheme.typography.bodySmall)
    c["rx"]?.let { Text("Busy mit anschließendem Empfang · $it") }
    c["streak"]?.let { Text("Verweigerungsdauer · $it ms") }
    c["max"]?.let { Text("Maximale Dauer · $it ms") }
    c["ref"]?.let { Text("Verweigerungen in Folge · $it") }
    c["err"]?.let { Text("Treiberfehler · $it") }
    c["gate"]?.let { Text("Gate-Verweigerungen · $it") }
    c["ceil"]?.let { Text("Ceiling-Auslösungen · $it") }
    c["slot"]?.let { Text("Slotdauer · $it ms") }
    c["cad"]?.let { Text("CAD-Symbole · $it") }
}

@Composable
private fun CadSection(data: CadReading) {
    HorizontalDivider()
    val mode = when (data.mode) {
        "on" -> "aktiv"
        "off" -> "aus"
        else -> "temporär"
    }
    Text("Adaptive CAD · $mode", style = MaterialTheme.typography.titleMedium)
    Text("Offset ${data.offset} · detPeak ${data.peak} · Chip-Basis ${data.base ?: "–"}")
    data.symbols?.let { Text("CAD-Symbole · $it") }
    data.busyCap?.let { Text("Busy Cap · ${if (it == 0) "aus" else it.percent()}") }
    if (data.points.size < 3 || data.points.any { it.busy == null || it.falsePositive == null || it.truePositive == null }) {
        Text("Arbeitspunkte unvollständig oder nicht verfügbar.", style = MaterialTheme.typography.bodySmall)
    }
    for (p in data.points) {
        val color = if (p.current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Offset ${p.offset} · detPeak ${p.peak}" + if (p.current) " · aktuell" else "",
                    style = MaterialTheme.typography.titleSmall)
                Text("${p.probes} Probes · ${p.busy ?: "–"} Busy")
                Text("Fehlalarme ${p.falsePositive ?: "–"} · Treffer ${p.truePositive ?: "–"}")
                p.incomplete?.let { Text("Unvollständig empfangen · $it") }
                Text("Fehlalarme je Probe · ${p.falsePercent.percent()}")
                RateBar(p.falsePercent)
            }
        }
    }
    data.sampler?.let { s ->
        Text("RSSI-Sampler", style = MaterialTheme.typography.titleMedium)
        Text("Mittlere Streuung · ${s.spread} dB")
        Text("Bursts ohne Streuung · ${s.zeroPercent} %")
        RateBar(s.zeroPercent)
        s.bursts?.let { Text("Bursts · $it") }
        val names = mapOf("r" to "RSSI-Abfragen", "b" to "Abgewiesene Abfragen",
            "a" to "Abgebrochene Bursts", "d" to "Durch Schlafphase blockiert")
        for ((key, count) in s.counters) Text("${names[key] ?: "Zähler $key"} · $count")
    }
}
