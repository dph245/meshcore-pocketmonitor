package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import de.meshcore.pocketmonitor.ble.PrivateSender
import de.meshcore.pocketmonitor.ble.RoomMembership
import de.meshcore.pocketmonitor.protocol.RoomAccess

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
    if (showLogin && session != null) {
        RoomLoginDialog(enabled && !loginBusy, onDismiss = { showLogin = false }) { password ->
            showLogin = false
            error = null
            submitting = true
            model.loginRoom(session, key, password) {
                submitting = false
                error = it
            }
        }
    }
}

@Composable
private fun RoomLoginDialog(enabled: Boolean, onDismiss: () -> Unit, onLogin: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    val valid = password.encodeToByteArray().size <= 15 && '\u0000' !in password
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Am Roomserver anmelden") },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Room-Passwort") },
                supportingText = { Text("Leer für Zugang über einen vorhandenen Berechtigungseintrag. Maximal 15 UTF-8-Bytes.") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true,
                isError = !valid,
            )
        },
        confirmButton = {
            TextButton(enabled = enabled && valid, onClick = { onLogin(password) }) { Text("Anmelden") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
