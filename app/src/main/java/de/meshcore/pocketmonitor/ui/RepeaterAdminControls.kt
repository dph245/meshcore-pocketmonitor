package de.meshcore.pocketmonitor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.meshcore.pocketmonitor.protocol.CompanionAction
import de.meshcore.pocketmonitor.protocol.RepeaterAdmin
import de.meshcore.pocketmonitor.protocol.RepeaterStatus
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RepeaterAdminControls(
    key: String,
    session: String,
    enabled: Boolean,
    model: MonitorViewModel,
    onChange: (CompanionAction, (Result<String?>) -> Unit) -> Unit,
) {
    val states by model.repeaterAdmin.collectAsStateWithLifecycle()
    val state = states[key]
    var editing by remember(session, key) { mutableStateOf(false) }
    var password by remember(session, key) { mutableStateOf("") }
    var pending by remember(session, key) { mutableStateOf<String?>(null) }
    var error by remember(session, key) { mutableStateOf<String?>(null) }
    val ready = enabled && pending == null
    val completed: (Result<String?>) -> Unit = {
        pending = null
        error = it.exceptionOrNull()?.message
    }

    Text("Repeater-Fernverwaltung", style = MaterialTheme.typography.titleSmall)
    Text(pending ?: state?.let { "Angemeldet · ${it.access.label}" } ?: "Nicht angemeldet")
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (editing) {
        val valid = RepeaterAdmin.validPassword(password)
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth(),
            enabled = ready,
            label = { Text("Repeater-Passwort") },
            supportingText = { Text("Maximal 15 UTF-8-Bytes. Bei vorhandenem Zugang kann das Feld leer bleiben.") },
            isError = !valid,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = ready && valid, onClick = {
                RepeaterAdmin.login(key, password)?.let { command ->
                    password = ""
                    editing = false
                    error = null
                    pending = "Warte auf Anmeldebestätigung …"
                    onChange(CompanionAction.Repeater.Login(key, command), completed)
                }
            }) { Text("Anmeldung senden") }
            TextButton(onClick = {
                password = ""
                editing = false
            }) { Text("Abbrechen") }
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = ready, onClick = {
                error = null
                editing = true
            }) { Text(if (state == null) "Anmelden" else "Neu anmelden") }
            TextButton(enabled = ready && state != null, onClick = {
                error = null
                pending = "Warte auf Repeater-Status …"
                onChange(CompanionAction.Repeater.ReadStatus(key), completed)
            }) { Text("Status abfragen") }
        }
    }
    state?.status?.let { status ->
        state.receivedAtMs?.let {
            Text("Status vom ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(it))}",
                style = MaterialTheme.typography.titleSmall)
        }
        RepeaterStatusDetails(status)
    }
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
