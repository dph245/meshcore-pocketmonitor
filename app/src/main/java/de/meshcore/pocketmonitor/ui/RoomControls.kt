package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import de.meshcore.pocketmonitor.ble.PrivateSender
import de.meshcore.pocketmonitor.ble.RoomMembership
import de.meshcore.pocketmonitor.protocol.RoomAccess
import de.meshcore.pocketmonitor.security.ServerCredentialTarget
import de.meshcore.pocketmonitor.security.ServerKind

@Composable
internal fun RoomControls(
    model: MonitorViewModel, key: String, sender: PrivateSender?, membership: RoomMembership?, loginBusy: Boolean,
) {
    val session = sender?.session
    var showLogin by remember(session, key) { mutableStateOf(false) }
    var error by remember(session, key) { mutableStateOf<String?>(null) }
    var submitting by remember(session, key) { mutableStateOf(false) }
    val signedIn = membership?.access != null
    val statusError = error ?: membership?.error
    val enabled = sender != null && !sender.busy && !submitting
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            statusError ?: when {
                session == null -> "Roomserver-Kontakt nicht verfügbar"
                membership?.pending == true -> "Anmeldung läuft …"
                membership?.access == RoomAccess.READ_WRITE -> "Angemeldet · Lesen und Schreiben"
                membership?.access == RoomAccess.READ_ONLY -> "Angemeldet · Nur lesen"
                else -> "Nicht angemeldet"
            },
            Modifier.weight(1f),
            color = if (statusError == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall, minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        if (signedIn && session != null) {
            TextButton(enabled = enabled, onClick = {
                error = null
                submitting = true
                model.logoutRoom(session, key) {
                    submitting = false
                    error = it
                }
            }) { Text("Abmelden") }
        } else {
            TextButton(enabled = enabled && !loginBusy, onClick = { showLogin = true }) { Text("Anmelden") }
        }
    }
    if (showLogin && sender != null) {
        val target = remember(sender.companion, key) { ServerCredentialTarget(sender.companion, key, ServerKind.ROOM) }
        AlertDialog(
            onDismissRequest = { showLogin = false },
            title = { Text("Am Roomserver anmelden") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ServerPasswordEditor(
                        target,
                        model.serverPasswords,
                        canSend = enabled && !loginBusy,
                        onCancel = { showLogin = false },
                    ) { password, save ->
                        showLogin = false
                        error = null
                        submitting = true
                        model.loginServer(
                            sender.session, target, password, save,
                            completed = {
                                submitting = false
                                if (it != null) error = it
                            },
                            storageError = { error = it },
                        )
                    }
                }
            },
            confirmButton = {},
        )
    }
}
