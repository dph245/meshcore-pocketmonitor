package de.meshcore.pocketmonitor.packet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun PacketLinkDialog(
    model: PacketRadioViewModel,
    link: Ax25Link.State,
    station: Ax25Station?,
    ready: Boolean,
    onClose: () -> Unit,
) {
    var destination by rememberSaveable { mutableStateOf("") }
    var path by rememberSaveable { mutableStateOf("") }
    var draft by rememberSaveable { mutableStateOf("") }
    val listening by model.linkListening.collectAsStateWithLifecycle()
    val idle = link.phase == Ax25Link.Phase.DOWN
    val peer = Ax25Station.parse(destination)
    val entries = if (path.isBlank()) emptyList() else path.split(',')
    val hops = entries.mapNotNull(Ax25Station::parse)
    val validPath = hops.size == entries.size && hops.size <= Ax25Address.MAX_VIA

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = idle,
            dismissOnClickOutside = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().imePadding().fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("AX.25-Verbindungsdialog", style = MaterialTheme.typography.titleLarge)
                Text(
                    link.statusText(),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (!ready) Text("Zuerst ein KISS-Gerät verbinden.")
                else if (station == null) Text("Zuerst das eigene Rufzeichen einstellen.")
                link.route?.let { route ->
                    val via = if (route.via.isEmpty()) "direkt" else "VIA ${route.via.joinToString(", ")}"
                    Text("${route.local} ↔ ${route.peer} · $via")
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    reverseLayout = true,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(link.messages.asReversed()) { message ->
                        Column {
                            val label = when (message.delivery) {
                                Ax25Link.Delivery.RECEIVED -> "Empfangen"
                                Ax25Link.Delivery.PENDING -> "Warte auf AX.25-Quittung"
                                Ax25Link.Delivery.ACKNOWLEDGED -> "Gesendet · AX.25 bestätigt"
                                Ax25Link.Delivery.UNCONFIRMED -> "Übertragung unbestätigt"
                            }
                            Text(label, style = MaterialTheme.typography.labelMedium)
                            Text(message.text.ifEmpty { "Leerer Text" })
                        }
                    }
                    if (idle) {
                        item(key = "connect") {
                            val keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Characters,
                                autoCorrectEnabled = false)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    destination, { destination = it.take(12) },
                                    Modifier.fillMaxWidth(),
                                    label = { Text("AX.25-Zielrufzeichen / SSID") }, singleLine = true,
                                    isError = destination.isNotBlank() && (peer == null || peer == station),
                                    keyboardOptions = keyboard,
                                )
                                OutlinedTextField(
                                    path, { path = it.take(80) }, Modifier.fillMaxWidth(),
                                    label = { Text("VIA (optional)") }, singleLine = true, isError = !validPath,
                                    supportingText = { Text("Bis zu sechs Rufzeichen, durch Kommas getrennt") },
                                    keyboardOptions = keyboard,
                                )
                                Button(
                                    enabled = ready && station != null && peer != null && peer != station && validPath,
                                    onClick = { peer?.let { model.connectLink(it, hops) } },
                                ) { Text("AX.25 verbinden") }
                                OutlinedButton(
                                    enabled = ready && station != null,
                                    onClick = { model.setListening(!listening) },
                                ) {
                                    Text(if (listening) "Eingehende Verbindungen deaktivieren" else
                                        "Eingehende Verbindungen erlauben")
                                }
                            }
                        }
                    }
                }
                if (link.phase == Ax25Link.Phase.UP && !link.draining) {
                    val limit = Ax25ConnectedFrame.maxTextBytes(link.route?.via?.size ?: 0)
                    val size = draft.encodeToByteArray().size
                    OutlinedTextField(
                        draft, { draft = it.take(512) }, Modifier.fillMaxWidth(), label = { Text("Dialogtext") },
                        maxLines = 3, isError = size > limit, supportingText = { Text("$size / $limit Byte (UTF-8)") },
                    )
                    Button(
                        enabled = ready && link.canSend && draft.isNotBlank() && size <= limit,
                        onClick = { if (model.sendLink(draft)) draft = "" },
                    ) { Text("Dialogtext senden") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (idle) {
                        OutlinedButton(onClick = onClose) { Text("Schließen") }
                    } else {
                        OutlinedButton(
                            onClick = { model.setListening(false); model.disconnectLink() },
                            enabled = !link.draining && link.phase != Ax25Link.Phase.RELEASING,
                        ) { Text("AX.25 trennen") }
                    }
                }
            }
        }
    }
}

private fun Ax25Link.State.statusText() = when (phase) {
    Ax25Link.Phase.DOWN -> when (result) {
        null, Ax25Link.Result.CLOSED -> "AX.25 getrennt"
        Ax25Link.Result.REMOTE_CLOSED -> "Gegenstation hat getrennt"
        Ax25Link.Result.REFUSED -> "Gegenstation hat die Verbindung abgelehnt"
        Ax25Link.Result.TIMEOUT -> "Keine passende Antwort nach Wiederholungen"
        Ax25Link.Result.RESET -> "Gegenstation hat den Link zurückgesetzt"
        Ax25Link.Result.TRANSPORT_LOST -> "KISS-Verbindung unterbrochen"
    }
    Ax25Link.Phase.CONNECTING -> if (draining) "Verbindungsaufbau wird beendet …" else "AX.25 wird verbunden …"
    Ax25Link.Phase.RELEASING -> "AX.25 wird getrennt …"
    Ax25Link.Phase.UP -> when {
        draining -> "Warte vor dem Trennen auf die Textquittung …"
        remoteBusy -> "Gegenstation vorübergehend nicht empfangsbereit (RNR)"
        waitingForAck -> "AX.25 verbunden · warte auf Textquittung"
        else -> "AX.25 verbunden"
    }
}
