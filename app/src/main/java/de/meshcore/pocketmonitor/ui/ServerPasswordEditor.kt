package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.meshcore.pocketmonitor.protocol.RepeaterAdmin
import de.meshcore.pocketmonitor.security.ServerCredentialTarget
import de.meshcore.pocketmonitor.security.ServerKind
import de.meshcore.pocketmonitor.security.ServerPasswords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ServerPasswordEditor(
    target: ServerCredentialTarget,
    passwords: ServerPasswords,
    canSend: Boolean,
    onCancel: () -> Unit,
    onSubmit: (String, Boolean) -> Unit,
) {
    val repeater = target.kind == ServerKind.REPEATER
    val scope = rememberCoroutineScope()
    var password by remember(target) { mutableStateOf("") }
    var edited by remember(target) { mutableStateOf(false) }
    var save by remember(target) { mutableStateOf(false) }
    var stored by remember(target) { mutableStateOf(false) }
    var busy by remember(target) { mutableStateOf(true) }
    var storageError by remember(target) { mutableStateOf<String?>(null) }
    LaunchedEffect(target, passwords) {
        try {
            passwords.load(target)?.let {
                stored = true
                if (!edited) {
                    password = it
                    save = true
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            storageError = "Gespeichertes Passwort konnte nicht gelesen werden."
        } finally {
            busy = false
        }
    }

    val valid = if (repeater) RepeaterAdmin.validPassword(password)
    else password.encodeToByteArray().size <= 15 && '\u0000' !in password
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = password,
            onValueChange = {
                edited = true
                password = it
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (repeater) "Repeater-Passwort" else "Room-Passwort") },
            supportingText = { Text("Maximal 15 UTF-8-Bytes. Bei vorhandenem Zugang kann das Feld leer bleiben.") },
            isError = !valid,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
        )
        Row(
            Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)
                .toggleable(value = save, enabled = !busy, role = Role.Checkbox, onValueChange = { save = it }),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = save, onCheckedChange = null, enabled = !busy)
            Text("Passwort auf diesem Gerät speichern")
        }
        storageError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (stored || storageError != null) {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        passwords.delete(target)
                        password = ""
                        edited = true
                        save = false
                        stored = false
                        storageError = null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        storageError = "Gespeichertes Passwort konnte nicht gelöscht werden."
                    } finally {
                        busy = false
                    }
                }
            }) { Text("Gespeichertes Passwort löschen") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = canSend && valid && !busy, onClick = { onSubmit(password, save) }) {
                Text(if (repeater) "Anmeldung senden" else "Anmelden")
            }
            TextButton(onClick = onCancel) { Text("Abbrechen") }
        }
    }
}
