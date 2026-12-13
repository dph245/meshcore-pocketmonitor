package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.meshcore.pocketmonitor.protocol.CompanionAction
import de.meshcore.pocketmonitor.protocol.CompanionContact
import de.meshcore.pocketmonitor.protocol.HopResolver
import de.meshcore.pocketmonitor.protocol.HopStatus
import de.meshcore.pocketmonitor.protocol.RepeaterNeighbourPage
import de.meshcore.pocketmonitor.protocol.RepeaterStatus
import de.meshcore.pocketmonitor.security.ServerCredentialTarget
import de.meshcore.pocketmonitor.security.ServerKind
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RepeaterAdminControls(
    key: String,
    companion: String,
    session: String,
    enabled: Boolean,
    model: MonitorViewModel,
    contacts: List<CompanionContact>,
) {
    val states by model.repeaterAdmin.collectAsStateWithLifecycle()
    val state = states[key]
    val target = remember(companion, key) { ServerCredentialTarget(companion, key, ServerKind.REPEATER) }
    var editing by remember(session, key) { mutableStateOf(false) }
    var pending by remember(session, key) { mutableStateOf<String?>(null) }
    var error by remember(session, key) { mutableStateOf<String?>(null) }
    var showNeighbours by rememberSaveable { mutableStateOf(state?.neighbours != null) }
    val ready = enabled && pending == null
    val completed: (Result<String?>) -> Unit = {
        pending = null
        error = it.exceptionOrNull()?.message
    }
    val readNeighbours: (Int) -> Unit = { offset ->
        showNeighbours = true
        error = null
        pending = "Warte auf Repeater-Nachbarn …"
        model.manageCompanion(session, CompanionAction.Repeater.ReadNeighbours(key, offset), completed)
    }

    Text(pending ?: state?.let { "Angemeldet · ${it.access.label}" } ?: "Nicht angemeldet")
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (editing) {
        ServerPasswordEditor(
            target,
            model.serverPasswords,
            canSend = ready,
            onCancel = { editing = false },
        ) { password, save ->
            editing = false
            error = null
            pending = "Warte auf Anmeldebestätigung …"
            model.loginServer(
                session, target, password, save,
                completed = {
                    pending = null
                    if (it != null) error = it
                },
                storageError = { error = it },
            )
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = ready, onClick = {
                error = null
                editing = true
            }) { Text(if (state == null) "Anmelden" else "Neu anmelden") }
            TextButton(enabled = ready && state != null, onClick = {
                showNeighbours = false
                error = null
                pending = "Warte auf Repeater-Status …"
                model.manageCompanion(session, CompanionAction.Repeater.ReadStatus(key), completed)
            }) { Text("Status abfragen") }
            TextButton(enabled = ready && state != null, onClick = { readNeighbours(0) }) {
                Text("Nachbarn abfragen")
            }
        }
    }
    if (showNeighbours) {
        state?.neighbours?.let { page ->
            val resolver = remember(contacts) { HopResolver(contacts) }
            RepeaterNeighbourDetails(page, resolver, ready && !editing, readNeighbours)
        }
    } else {
        state?.status?.let { status ->
            state.receivedAtMs?.let {
                Text("Status vom ${receivedAtLabel(it)}", style = MaterialTheme.typography.titleSmall)
            }
            RepeaterStatusDetails(status)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepeaterNeighbourDetails(
    page: RepeaterNeighbourPage,
    resolver: HopResolver,
    enabled: Boolean,
    readPage: (Int) -> Unit,
) {
    Text("Nachbarliste vom ${receivedAtLabel(page.receivedAtMs)}", style = MaterialTheme.typography.titleSmall)
    when {
        page.total == 0 -> Text("Der Repeater meldet keine Nachbarn.")
        page.entries.isEmpty() -> Text("Diese Seite ist leer. Der Repeater meldet ${page.total} Nachbarn.")
        else -> Text("${page.offset + 1}–${page.offset + page.entries.size} von ${page.total} · zuletzt gehört zuerst")
    }
    val repeatedPrefixes = remember(page) { page.entries.groupingBy { it.prefix }.eachCount() }
    page.entries.forEach { neighbour ->
        val resolved = resolver.resolve(neighbour.prefix)
        val name = when {
            repeatedPrefixes.getValue(neighbour.prefix) > 1 || resolved.status == HopStatus.AMBIGUOUS ->
                "${neighbour.prefix} · mehrdeutig"
            resolved.status == HopStatus.UNIQUE -> "${resolved.matches.single().displayName} · ${neighbour.prefix}"
            else -> "${neighbour.prefix} · unbekannt"
        }
        val snr = String.format(Locale.GERMAN, "%.2f", neighbour.snrDb)
        Text(name, style = MaterialTheme.typography.bodyMedium)
        Text("Vor ${heardAge(neighbour.heardSecondsAgo)} gehört · SNR $snr dB",
            style = MaterialTheme.typography.bodySmall)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        page.previousOffset?.let { offset ->
            TextButton(enabled = enabled, onClick = { readPage(offset) }) { Text("Zurück") }
        }
        page.nextOffset?.let { offset ->
            TextButton(enabled = enabled, onClick = { readPage(offset) }) { Text("Weiter") }
        }
    }
}

private fun receivedAtLabel(timeMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(timeMs))

private fun heardAge(seconds: Long): String = when {
    seconds >= 86_400 -> "${seconds / 86_400} d ${seconds / 3_600 % 24} h"
    seconds >= 3_600 -> "${seconds / 3_600} h ${seconds / 60 % 60} min"
    seconds >= 60 -> "${seconds / 60} min ${seconds % 60} s"
    else -> "$seconds s"
}

@Composable
private fun RepeaterStatusDetails(status: RepeaterStatus) {
    val snr = String.format(Locale.GERMAN, "%.2f", status.lastSnrDb)
    val errorFlags = status.errorFlags.toString(16).uppercase(Locale.ROOT).padStart(4, '0')
    Text("Akku ${status.batteryMv} mV · TX-Warteschlange ${status.txQueue}")
    Text("Rauschpegel ${status.noiseFloorDbm} dBm · letzter RSSI ${status.lastRssiDbm} dBm · letztes SNR $snr dB")
    Text("Betriebszeit ${status.uptimeSeconds} s · Airtime TX ${status.txAirtimeSeconds} s / RX ${status.rxAirtimeSeconds} s")
    Text("Pakete TX ${status.packetsSent} / RX ${status.packetsReceived}")
    Text("Flood TX ${status.sentFlood} / RX ${status.receivedFlood} · Direct TX ${status.sentDirect} / RX ${status.receivedDirect}")
    Text("Duplikate Flood ${status.floodDuplicates} / Direct ${status.directDuplicates}")
    Text("RX-Fehler ${status.receiveErrors} · Fehlerflags 0x$errorFlags")
}
