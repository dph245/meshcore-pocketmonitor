package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import de.meshcore.pocketmonitor.ble.ManagementStatus
import de.meshcore.pocketmonitor.protocol.GpsQuery
import de.meshcore.pocketmonitor.protocol.GpsSnapshot
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GpsTab(status: ManagementStatus?, model: MonitorViewModel, modifier: Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("GPS-Diagnose", style = MaterialTheme.typography.titleLarge)
        if (status == null || status.cliTextLimit == null || !status.available) {
            Text(when {
                status == null -> "Bitte einen Companion verbinden."
                !status.available -> "Bitte den Companion erneut verbinden."
                else -> "Die lokale GPS-Diagnose benötigt Companion-Protokoll 14 oder neuer."
            })
            return@Column
        }
        var snapshot by remember { mutableStateOf<GpsSnapshot?>(null) }
        var samples by remember { mutableStateOf(emptyList<Pair<Long?, Long?>>()) }
        var observed by remember { mutableStateOf<Long?>(null) }
        var updated by remember { mutableStateOf("") }
        var live by remember { mutableStateOf(false) }
        var interval by remember { mutableIntStateOf(5) }
        var refresh by remember { mutableIntStateOf(1) }
        var completed by remember { mutableIntStateOf(0) }
        var busy by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var raw by remember { mutableStateOf(false) }
        LaunchedEffect(lifecycle, refresh, live) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (!live && completed == refresh) return@repeatOnLifecycle
                val manual = refresh != completed
                var queries = if (manual) GpsQuery.entries.toSet() else snapshot?.supported.orEmpty()
                val started = android.os.SystemClock.elapsedRealtime()
                observed = null
                var waitingForFix = false
                do {
                    busy = true
                    val reading = try {
                        model.readGpsDiagnostics(status.session, queries)
                    } finally {
                        busy = false
                    }
                    val result = reading ?: GpsSnapshot(emptyMap())
                    completed = refresh
                    failed = result.raw.isEmpty()
                    snapshot = result
                    updated = DateFormat.getTimeInstance().format(Date())
                    if (!result.hasReceiver) {
                        live = false
                        break
                    }
                    if (live && observed == null) {
                        if (result.liveFix == false) waitingForFix = true
                        if (waitingForFix && result.liveFix == true) {
                            observed = (android.os.SystemClock.elapsedRealtime() - started) / 1000
                        }
                    }
                    queries = result.supported
                    samples = (samples + (result.sats?.toLong() to result.ttff)).takeLast(60)
                    if (!live) break
                    delay(interval * 1000L)
                } while (live)
            }
        }
        val data = snapshot
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { live = !live }, enabled = live || data?.hasReceiver == true) {
                Text(if (live) "Live stoppen" else "Live starten")
            }
            OutlinedButton(onClick = { refresh++ }, enabled = !busy) { Text("Aktualisieren") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text("Pause", style = MaterialTheme.typography.labelLarge)
            for (seconds in listOf(2, 5, 15, 30)) {
                FilterChip(interval == seconds, { interval = seconds }, { Text("$seconds s") })
            }
        }
        StableStatus(when {
            busy -> "GPS-Daten werden abgefragt …"
            failed -> "Abruf fehlgeschlagen. Bitte erneut versuchen."
            else -> "Abfrage · $updated"
        }, listOf("GPS-Daten werden abgefragt …", "Abruf fehlgeschlagen. Bitte erneut versuchen."),
            style = MaterialTheme.typography.bodySmall)
        if (data == null || failed) return@Column
        data.hint?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        observed?.let { Text("Erster Fix nach ca. $it s Live-Beobachtung") }
        GpsSkyPanel(data, updated)
        GpsValues("Empfänger", data.overview)
        if (data.systems.isNotEmpty()) {
            Text("Verfolgte Satelliten", style = MaterialTheme.typography.titleMedium)
            val max = data.systems.maxOf { it.second }.coerceAtLeast(1)
            for ((name, count) in data.systems) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f))
                    LinearProgressIndicator(progress = { count.toFloat() / max }, modifier = Modifier.weight(1.5f))
                    Text("  $count")
                }
            }
        }
        GpsValues("Statistik und Modul", data.details)
        if (samples.size >= 2) {
            GpsChart("Satelliten", samples.map { it.first })
            GpsChart("Letzte Fixdauer (s)", samples.map { it.second })
        }
        TextButton(onClick = { raw = !raw }) {
            Text(if (raw) "Rohantworten ausblenden" else "CLI-Rohantworten anzeigen")
        }
        if (raw) for ((query, reply) in data.raw) {
            Text(query.command, style = MaterialTheme.typography.labelLarge)
            Text(reply, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun GpsValues(title: String, values: Map<String, String>) {
    if (values.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            for ((label, value) in values) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.weight(1.1f), style = MaterialTheme.typography.bodyMedium)
                    Text(value, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun GpsChart(title: String, values: List<Long?>) {
    val peak = values.filterNotNull().maxOrNull() ?: return
    val color = MaterialTheme.colorScheme.primary
    Text("$title · ${values.size} Abfragen · Max. $peak", style = MaterialTheme.typography.labelLarge)
    Canvas(Modifier.fillMaxWidth().height(64.dp).semantics {
        contentDescription = values.joinToString { it?.toString() ?: "fehlend" }
    }) {
        var previous: Offset? = null
        values.forEachIndexed { index, value ->
            val point = value?.let {
                Offset(4 + (size.width - 8) * index / values.lastIndex,
                    4 + (size.height - 8) * (1 - it.toFloat() / peak.coerceAtLeast(1)))
            }
            if (point != null) {
                previous?.let { drawLine(color, it, point, 2.dp.toPx()) }
                drawCircle(color, 3f, point)
            }
            previous = point
        }
    }
}
