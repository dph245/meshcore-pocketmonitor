package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.meshcore.pocketmonitor.ble.PrivateSender
import de.meshcore.pocketmonitor.protocol.GroupSend
import de.meshcore.pocketmonitor.protocol.PrivateRetryOptions

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PrivateComposer(
    draft: String, changeDraft: (String) -> Unit, sender: PrivateSender?, submitting: Boolean, error: String?,
    options: PrivateRetryOptions, changeOptions: (PrivateRetryOptions) -> Unit,
    onResetPath: () -> Unit,
    room: Boolean = false,
    canSend: Boolean = true,
    onSend: (String, PrivateRetryOptions) -> Unit,
) {
    var showOptions by remember { mutableStateOf(false) }
    val size = remember(draft) { GroupSend.textBytes(draft)?.size }
    val limit = if (room) minOf(150, sender?.textLimit ?: 150) else sender?.textLimit ?: 158
    OutlinedTextField(
        value = draft,
        onValueChange = changeDraft,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(if (room) "Room-Beitrag" else "Private Nachricht") },
        supportingText = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${size ?: 0} / $limit Bytes")
                // Keep the status measured even when idle so the composer height stays stable.
                val statusVisibility = if (sender?.busy == true) Modifier
                    else Modifier.alpha(0f).clearAndSetSemantics { }
                Text("Companion beschäftigt", Modifier.weight(1f).then(statusVisibility), textAlign = TextAlign.End)
            }
        },
        isError = size != null && size > limit,
        maxLines = 4,
    )
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (sender == null && !room) {
        Text("Senden benötigt einen verbundenen Companion mit eindeutigem Kontakt.",
            style = MaterialTheme.typography.bodySmall)
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = { onSend(draft, options) },
            enabled = canSend && sender != null && !sender.busy && !submitting && size != null && size <= limit,
        ) { Text("Senden") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { showOptions = true }, enabled = !submitting) {
                Text("Versand · ${if (options.manualRouting) "MANUELL" else "AUTO"}")
            }
            TextButton(onClick = onResetPath, enabled = sender != null && !sender.busy && !submitting) {
                Text("Pfad zurücksetzen")
            }
        }
    }
    if (showOptions) {
        PrivateSendOptionsDialog(options, sender, onSave = {
            changeOptions(it)
            showOptions = false
        }, onDismiss = { showOptions = false })
    }
}
