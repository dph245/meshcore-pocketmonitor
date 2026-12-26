package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import de.meshcore.pocketmonitor.ble.ConnectionStatus
import de.meshcore.pocketmonitor.protocol.CompanionAction
import de.meshcore.pocketmonitor.protocol.CompanionManagement
import de.meshcore.pocketmonitor.protocol.ContactCategory
import de.meshcore.pocketmonitor.protocol.DiscoverInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.meshcore.pocketmonitor.ble.DiscoverWait
import de.meshcore.pocketmonitor.protocol.DiscoverHistory
import de.meshcore.pocketmonitor.protocol.DiscoverPhase
import de.meshcore.pocketmonitor.protocol.DiscoverReception
import de.meshcore.pocketmonitor.protocol.DiscoverRun
import de.meshcore.pocketmonitor.protocol.HopStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val cooldownMessage = "Sendesperre aktiv."
private val discoverMessages = DiscoverWait.entries.map { "${it.message} $cooldownMessage" }

@Composable
internal fun DiscoverView(
    history: DiscoverHistory,
    connection: ConnectionStatus,
    model: MonitorViewModel,
    unavailable: String?,
    onSend: () -> Unit,
    selectedTag: Long?,
    onSelect: (Long?) -> Unit,
    modifier: Modifier,
) {
    val selected = history.runs.lastOrNull { it.tag.toLong() == selectedTag } ?: history.runs.lastOrNull()
    var details by remember(selected?.tag) { mutableStateOf<DiscoverReception?>(null) }
    details?.let { reception ->
        if (selected != null) DiscoverDetails(selected, reception, connection, model) { details = null }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Direkte Repeater", style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = {
                    onSelect(null)
                    onSend()
                },
                enabled = unavailable == null && !history.busy && !history.coolingDown,
            ) {
                Text("DISCOVER senden")
            }
        }
        Text("RX: Antwort am Companion · TX: Anfrage am Repeater", style = MaterialTheme.typography.bodySmall)
        val status = when {
            !history.coolingDown || history.busy -> unavailable
            unavailable == null -> cooldownMessage
            else -> "$unavailable $cooldownMessage"
        }
        StableStatus(status, discoverMessages, style = MaterialTheme.typography.bodySmall)
        if (selected == null) {
            Text("Noch kein Suchlauf.")
        } else {
            RunPicker(history.runs, selected, onSelect)
            Text(selected.statusText(), style = MaterialTheme.typography.bodySmall)
            if (selected.phase != DiscoverPhase.AWAITING_REPLY && selected.omitted > 0) {
                Text("Nur die ersten ${selected.receptions.size} Antworten werden angezeigt. ${selected.omitted} weitere gezählt.",
                    style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
            if (selected.phase == DiscoverPhase.COMPLETE && selected.receptions.isEmpty()) {
                Text("Keine Antworten.", style = MaterialTheme.typography.bodySmall)
            }
            if (selected.phase != DiscoverPhase.AWAITING_REPLY) {
                key(selected.tag) {
                    LazyColumn(Modifier.weight(1f)) {
                        itemsIndexed(selected.receptions, key = { index, _ -> index }) { _, reception ->
                            DiscoverRow(selected, reception) { details = reception }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RunPicker(runs: List<DiscoverRun>, selected: DiscoverRun, onSelect: (Long) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Suchlauf ${selected.label()}",
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("▾")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (run in runs.asReversed()) {
                DropdownMenuItem(
                    text = { Text(run.label()) },
                    onClick = {
                        expanded = false
                        onSelect(run.tag.toLong())
                    },
                )
            }
        }
    }
}

private fun DiscoverRun.label(): String =
    "${startedAtMs.asTime()} · ${answerCount()} · Tag ${tag.toString(16).uppercase().padStart(8, '0')}"

@Composable
private fun DiscoverRow(run: DiscoverRun, reception: DiscoverReception, open: () -> Unit) {
    val response = reception.response
    val identity = remember(run.resolver, response.publicKeyOrPrefix) {
        run.resolver.resolve(response.publicKeyOrPrefix)
    }
    val prefix = identity.prefix.take(16)
    val reported = run.answers[response.publicKeyOrPrefix to DiscoverInfo.OWNER]?.substringBefore('\n')?.trim()
    val name = when (identity.status) {
        HopStatus.UNKNOWN -> reported?.ifBlank { null } ?: "$prefix · unbekannt"
        HopStatus.AMBIGUOUS -> "$prefix · mehrdeutig (${identity.matches.size})"
        HopStatus.UNIQUE -> identity.matches.single().name.ifBlank { prefix }
    }
    val repeater = response.nodeType == ContactCategory.REPEATER.type
    Column(Modifier.fillMaxWidth().then(if (repeater) Modifier.clickable(onClickLabel = "Repeater-Details", onClick = open) else Modifier).padding(vertical = 5.dp)) {
        Text(if (repeater) "$name  ›" else name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DiscoverSnr("RX", reception.rxSnrDb)
            DiscoverSnr("TX", response.requestSnrDb)
        }
        val info = buildList {
            add("RSSI ${reception.rssiDbm} dBm")
            add("${reception.receivedAtMs.asTime()} · Antwort ${String.format(Locale.GERMAN, "%.2f", reception.latencyMs / 1000.0)} s")
            if (reception.late) add("verspätet")
            if (reception.duplicate) add("Duplikat")
        }
        Text(info.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    }
}

private fun DiscoverRun.answerCount(): String {
    val count = if (phase == DiscoverPhase.AWAITING_REPLY) 0L else receptions.size + omitted
    return if (count == 1L) "1 Antwort" else "$count Antworten"
}

private fun DiscoverRun.statusText() = when (phase) {
    DiscoverPhase.AWAITING_REPLY -> "Warte auf Companion-Bestätigung"
    DiscoverPhase.LISTENING -> "Zum Senden angenommen, warte auf Antworten"
    DiscoverPhase.COMPLETE -> "Antwortfenster beendet"
    DiscoverPhase.FAILED -> "Fehlgeschlagen. $message"
    DiscoverPhase.DISCONNECTED -> "Abgebrochen. $message"
}

private val discoverTime = DateTimeFormatter.ofPattern("HH:mm:ss")

private fun Long.asTime(): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(discoverTime)

@Composable
private fun DiscoverSnr(direction: String, db: Double) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(String.format(Locale.GERMAN, "%s %+.2f dB", direction, db), style = MaterialTheme.typography.bodyMedium)
        SnrBars(db)
    }
}

@Composable
private fun DiscoverDetails(
    run: DiscoverRun, reception: DiscoverReception, connection: ConnectionStatus,
    model: MonitorViewModel, dismiss: () -> Unit,
) {
    val key = reception.response.publicKeyOrPrefix.uppercase()
    val same = run.companionId != null && run.companionId == connection.contacts.journalName
    val management = connection.management?.takeIf { same }
    val contact = connection.contacts.book?.list?.contacts?.find { same && it.publicKey == key }
    val details = run.answers[key to DiscoverInfo.OWNER]
    val reportedName = details?.substringBefore('\n')?.trim()
    val regions = run.answers[key to DiscoverInfo.REGIONS]
    var editedName by remember { mutableStateOf<String?>(null) }
    val name = editedName ?: reportedName?.takeIf { it.isNotBlank() } ?: key.take(8)
    var pending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val reason = when {
        !reception.response.fullPublicKey -> "Nur ein Schlüsselpräfix empfangen."
        management == null -> "Bitte denselben Companion verbinden."
        !management.available -> "Companion erneut verbinden."
        management.busy -> "Laufenden Companion-Vorgang abwarten."
        else -> null
    }
    val enabled = reason == null && !pending
    fun execute(action: CompanionAction) {
        if (!enabled || management == null) return
        pending = true
        message = null
        model.manageCompanion(management.session, action) { result ->
            pending = false
            result.onFailure { message = it.message }.onSuccess {
                if (action is CompanionAction.AddContact) message = "Gespeichert. Schlüsselabfrage und Kontaktliste bestätigt."
            }
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(contact?.displayName ?: "Repeater-Details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(key, style = MaterialTheme.typography.bodySmall)
                RepeaterInfoActions(details, regions, enabled) { info ->
                    execute(CompanionAction.ReadDiscoverInfo(run.tag, key, info))
                }
                HorizontalDivider()
                if (reception.response.fullPublicKey) {
                    if (contact != null) {
                        Text("Bereits im Kontaktbuch.")
                    } else {
                        OutlinedTextField(name, { editedName = it }, singleLine = true, label = { Text("Kontaktname") },
                            supportingText = { Text("Maximal 31 UTF-8-Bytes · direkt ohne Hops") })
                    }
                    val add = CompanionAction.AddContact(key, name, ContactCategory.REPEATER, discovered = true)
                    Button(
                        onClick = { execute(add) },
                        enabled = enabled && contact == null && connection.contacts.canRefresh &&
                            CompanionManagement.addContact(add) != null,
                    ) {
                        Text("Als Repeater speichern")
                    }
                }
                if (!pending && message != null) Text(message.orEmpty())
                if (pending) Text("Warte auf Antwort …") else reason?.let { Text(it) }
            }
        },
        confirmButton = { TextButton(dismiss) { Text("Schließen") } },
    )
}

@Composable
internal fun RepeaterInfoActions(
    details: String?,
    regions: String?,
    enabled: Boolean,
    request: (DiscoverInfo) -> Unit,
) {
    val reportedName = details?.substringBefore('\n')?.trim()
    val owner = details?.substringAfter('\n')
    Text("Direkter Abruf ohne Hops. Ein abweichender Kontaktpfad wird vorübergehend geändert und anschließend wiederhergestellt.", style = MaterialTheme.typography.bodySmall)
    OutlinedButton({ request(DiscoverInfo.OWNER) }, enabled = enabled) {
        Text("Name und Eigentümerinfo abrufen")
    }
    reportedName?.let { Text("Name · " + it.ifBlank { "Keine Angabe" }) }
    owner?.let { Text("Eigentümerinfo · " + it.ifBlank { "Keine Angabe" }) }
    OutlinedButton({ request(DiscoverInfo.REGIONS) }, enabled = enabled) {
        Text("Regionen (Scopes) abrufen")
    }
    regions?.let { Text(it.split(',').filter(String::isNotBlank).joinToString(", ").ifBlank { "Keine Regionen gemeldet." }) }
}
