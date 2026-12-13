package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.meshcore.pocketmonitor.ble.ManagementStatus
import de.meshcore.pocketmonitor.ble.PrivateSender
import de.meshcore.pocketmonitor.protocol.CompanionAction
import de.meshcore.pocketmonitor.protocol.CompanionContact
import de.meshcore.pocketmonitor.protocol.HopResolver
import de.meshcore.pocketmonitor.protocol.HopStatus
import de.meshcore.pocketmonitor.protocol.PrivateRetryOptions
import de.meshcore.pocketmonitor.protocol.QueuedMessage
import de.meshcore.pocketmonitor.protocol.RepeaterAccess
import de.meshcore.pocketmonitor.protocol.RepeaterCli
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
    repeater: CompanionContact,
    companion: String,
    management: ManagementStatus,
    enabled: Boolean,
    model: MonitorViewModel,
    contacts: List<CompanionContact>,
) {
    val key = repeater.publicKey
    val session = management.session
    val states by model.repeaterAdmin.collectAsStateWithLifecycle()
    val state = states[key]
    val optionsRevision by model.privateOptionsRevision.collectAsStateWithLifecycle()
    val options = remember(companion, key, optionsRevision) { model.repeaterRoutingOptions(companion, key) }
    val target = remember(companion, key) { ServerCredentialTarget(companion, key, ServerKind.REPEATER) }
    var editing by remember(session, key) { mutableStateOf(false) }
    var pending by remember(session, key) { mutableStateOf<String?>(null) }
    var error by remember(session, key) { mutableStateOf<String?>(null) }
    var showNeighbours by rememberSaveable { mutableStateOf(state?.neighbours != null) }
    var showRouting by remember(session, key) { mutableStateOf(false) }
    var showCli by remember(session, key) { mutableStateOf(false) }
    val ready = enabled && pending == null
    val completed: (Result<String?>) -> Unit = {
        pending = null
        error = it.exceptionOrNull()?.message
    }
    val readNeighbours: (Int) -> Unit = { offset ->
        showNeighbours = true
        error = null
        pending = "Warte auf Repeater-Nachbarn …"
        model.manageCompanion(session, CompanionAction.Repeater.ReadNeighbours(key, offset, options), completed)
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
                model.manageCompanion(session, CompanionAction.Repeater.ReadStatus(key, options), completed)
            }) { Text("Status abfragen") }
            TextButton(enabled = ready && state != null, onClick = { readNeighbours(0) }) {
                Text("Nachbarn abfragen")
            }
            TextButton(enabled = pending == null, onClick = { showRouting = true }) {
                Text("Routing · ${if (options.manualRouting) "MANUELL" else "AUTO"}")
            }
            TextButton(onClick = { showCli = true }) { Text("Repeater-CLI") }
        }
    }
    if (showCli) {
        val limit = management.repeaterCliTextLimit
        CliTerminal(
            title = "Repeater-CLI · ${repeater.displayName}",
            terminal = model.repeaterCliTerminal(session, target),
            busy = !enabled || pending != null,
            unavailable = when {
                !management.available -> "Companion erneut verbinden."
                state?.access != RepeaterAccess.ADMIN -> "Für die CLI mit Admin-Rechten am Repeater anmelden."
                limit == null -> "Repeater-CLI benötigt BLE-MTU ≥ ${QueuedMessage.MIN_BLE_SYNC_MTU} oder TCP."
                else -> null
            },
            showInput = limit != null && state?.access == RepeaterAccess.ADMIN,
            isValidInput = { limit != null && RepeaterCli.textBytes(it, limit) != null },
            onRun = { command, onResult ->
                model.manageCompanion(session, CompanionAction.Repeater.RunCli(key, command, options), onResult)
            },
            onDismiss = { showCli = false },
        )
    }
    if (showRouting) {
        val sender by model.privateSender.collectAsStateWithLifecycle()
        RepeaterRoutingDialog(
            options, contacts, sender?.takeIf { it.session == session && it.companion == companion },
            onSave = {
                model.saveRepeaterRoutingOptions(companion, key, it)
                showRouting = false
            },
            onDismiss = { showRouting = false },
        )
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

@Composable
private fun RepeaterRoutingDialog(
    options: PrivateRetryOptions,
    repeaters: List<CompanionContact>,
    sender: PrivateSender?,
    onSave: (PrivateRetryOptions) -> Unit,
    onDismiss: () -> Unit,
) {
    var manual by remember { mutableStateOf(options.manualRouting) }
    var route by remember { mutableStateOf(options.manualRoute) }
    var editRoute by remember { mutableStateOf(false) }
    var directRetries by remember { mutableIntStateOf(options.pathAttempts - 1) }
    var floodRetries by remember { mutableIntStateOf(options.floodAttempts - 1) }
    var fallback by remember { mutableStateOf(options.resetPathForFlood) }
    if (editRoute) {
        PrivateRouteEditor(route, repeaters, sender?.firmwareVersion, sender?.pathHashWidth ?: 1, onSave = {
            route = it
            manual = true
            editRoute = false
        }, onDismiss = { editRoute = false })
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Repeater-Routing") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Für Anmeldung, Status und Nachbarliste.", style = MaterialTheme.typography.bodySmall)
                DirectRoutingOptions(manual, route, onModeChange = { manual = it }, onEdit = { editRoute = true })
                HorizontalDivider()
                RetryOptions("Direct-Retries", directRetries) { directRetries = it }
                RetryOptions("Flood-Retries", floodRetries) { floodRetries = it }
                Text("Zusätzliche Versuche, wenn die Funkantwort ausbleibt.", style = MaterialTheme.typography.bodySmall)
                FloodFallbackOption(fallback) { fallback = it }
            }
        },
        confirmButton = {
            TextButton(enabled = !manual || route != null, onClick = {
                onSave(options.copy(
                    pathAttempts = directRetries + 1, floodAttempts = floodRetries + 1,
                    resetPathForFlood = fallback, manualRouting = manual, manualRoute = route,
                ))
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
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
        else -> {
            Text("${page.offset + 1}–${page.offset + page.entries.size} von ${page.total} · zuletzt gehört zuerst")
            RepeaterNeighbourTable(page, resolver)
        }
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

@Composable
private fun RepeaterNeighbourTable(page: RepeaterNeighbourPage, resolver: HopResolver) {
    val repeatedPrefixes = remember(page) { page.entries.groupingBy { it.prefix }.eachCount() }
    val headerStyle = MaterialTheme.typography.labelMedium
    Column {
        RepeaterNeighbourRow(
            name = { Text("Nachbar", style = headerStyle) },
            age = { Text("Zuletzt gehört", style = headerStyle, textAlign = TextAlign.End) },
            signal = { Text("SNR (dB)", style = headerStyle, textAlign = TextAlign.End) },
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer),
        )
        page.entries.forEach { neighbour ->
            val resolved = resolver.resolve(neighbour.prefix)
            val name = when {
                repeatedPrefixes.getValue(neighbour.prefix) > 1 || resolved.status == HopStatus.AMBIGUOUS ->
                    "Mehrdeutig"
                resolved.status == HopStatus.UNIQUE -> resolved.matches.single().displayName
                else -> "Unbekannt"
            }
            HorizontalDivider()
            RepeaterNeighbourRow(
                name = {
                    Text(name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        neighbour.prefix,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                age = {
                    Text(heardAge(neighbour.heardSecondsAgo), style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.End)
                },
                signal = {
                    Text(
                        String.format(Locale.GERMAN, "%.2f", neighbour.snrDb),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.End,
                    )
                    SnrBars(neighbour.snrDb)
                },
            )
        }
    }
}

@Composable
private fun RepeaterNeighbourRow(
    name: @Composable () -> Unit,
    age: @Composable () -> Unit,
    signal: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(0.52f), content = { name() })
        Column(Modifier.weight(0.27f), horizontalAlignment = Alignment.End, content = { age() })
        Column(
            Modifier.weight(0.21f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.End,
            content = { signal() },
        )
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
