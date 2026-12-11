package de.meshcore.pocketmonitor.packet

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.meshcore.pocketmonitor.ble.CompanionDevice
import de.meshcore.pocketmonitor.ble.scanPermissions
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class PacketRadioActivity : ComponentActivity() {
    private lateinit var model: PacketRadioViewModel

    private val requestScan = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasPermissions()) model.startScan() else model.permissionDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model = ViewModelProvider(this)[PacketRadioViewModel::class.java]
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                PacketRadioScreen(model, onBack = ::finish, onScan = {
                    if (hasPermissions()) model.startScan() else requestScan.launch(scanPermissions())
                })
            }
        }
    }

    override fun onStop() {
        model.stopScan()
        super.onStop()
    }

    private fun hasPermissions() = scanPermissions().all {
        checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PacketRadioScreen(model: PacketRadioViewModel, onBack: () -> Unit, onScan: () -> Unit) {
    val scan by model.scan.collectAsStateWithLifecycle()
    val connection by model.connection.collectAsStateWithLifecycle()
    val station by model.station.collectAsStateWithLifecycle()
    val rows by model.rows.collectAsStateWithLifecycle()
    val draft by model.draft.collectAsStateWithLifecycle()
    val link by model.linkState.collectAsStateWithLifecycle()
    var showLink by rememberSaveable { mutableStateOf(false) }
    var editStation by rememberSaveable { mutableStateOf(false) }
    var destination by rememberSaveable { mutableStateOf("") }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding()) {
            TopAppBar(
                title = { Text("Packet Radio") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Zurück") } },
                windowInsets = WindowInsets(0, 0, 0, 0),
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "connection") {
                    PacketConnection(
                        scan, connection, onScan, model::stopScan, model::select, model::connect, model::disconnect,
                    )
                }
                item(key = "station") {
                    OutlinedButton(onClick = { editStation = true }) {
                        Text(station?.let { "Eigenes Rufzeichen · $it" } ?: "Eigenes Rufzeichen einstellen")
                    }
                }
                item(key = "connected") {
                    OutlinedButton(onClick = { showLink = true }) { Text("AX.25-Verbindungsdialog") }
                }
                item(key = "compose") {
                    PacketComposer(station, connection, destination, { destination = it }, draft, model::editDraft, model::send)
                }
                item(key = "monitor") {
                    HorizontalDivider(Modifier.padding(bottom = 8.dp))
                    Text("AX.25-Monitor", style = MaterialTheme.typography.titleMedium)
                    if (rows.isEmpty()) Text("Noch keine KISS-Datenframes.")
                }
                items(rows, key = { it.id }) { row -> PacketMonitorItem(row) }
            }
        }
    }
    if (showLink) PacketLinkDialog(model, link, station, connection.ready) {
        model.setListening(false)
        showLink = false
    }
    if (editStation) StationDialog(station, onDismiss = { editStation = false }) {
        model.saveStation(it)
        editStation = false
    }
}

@Composable
private fun PacketConnection(
    scan: PacketScan,
    connection: KissBleStatus,
    onScan: () -> Unit,
    onStopScan: () -> Unit,
    onSelect: (CompanionDevice) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            connection.message,
            color = if (connection.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = if (scan.running) onStopScan else onScan, enabled = !connection.active) {
                Text(if (scan.running) "Scan stoppen" else "Geräte suchen")
            }
            Button(
                onClick = if (connection.active) onDisconnect else onConnect,
                enabled = connection.active || scan.selected != null,
            ) { Text(if (connection.active) "Trennen" else "Verbinden") }
        }
        if (scan.devices.isNotEmpty() && !connection.active) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            Column {
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        scan.selected?.let { "${it.name} · ${it.address}" } ?: "ZInkPacket-Gerät auswählen",
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    scan.devices.forEach { device ->
                        DropdownMenuItem(
                            text = { Text("${device.name} · ${device.address}") },
                            onClick = { onSelect(device); expanded = false },
                        )
                    }
                }
            }
        }
        scan.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun PacketComposer(
    station: Ax25Station?,
    connection: KissBleStatus,
    destination: String,
    onDestination: (String) -> Unit,
    draft: String,
    onEdit: (String) -> Unit,
    onSend: (Ax25Station) -> Unit,
) {
    val target = Ax25Station.parse(destination)
    val size = draft.encodeToByteArray().size
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = destination, onValueChange = { onDestination(it.take(12)) }, label = { Text("Zielrufzeichen / SSID") },
            modifier = Modifier.fillMaxWidth(), singleLine = true, isError = destination.isNotBlank() && target == null,
            enabled = !connection.sending, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        )
        OutlinedTextField(
            value = draft, onValueChange = onEdit, label = { Text("Textnachricht") },
            modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4,
            isError = size > Ax25Ui.MAX_TEXT_BYTES, enabled = !connection.sending,
            supportingText = { Text("$size / ${Ax25Ui.MAX_TEXT_BYTES} Byte (UTF-8)") },
        )
        Button(
            enabled = connection.ready && !connection.sending && station != null && target != null &&
                draft.isNotBlank() && size <= Ax25Ui.MAX_TEXT_BYTES,
            onClick = { target?.let(onSend) },
        ) { Text("UI-Frame senden") }
    }
}

@Composable
private fun StationDialog(station: Ax25Station?, onDismiss: () -> Unit, onSave: (Ax25Station) -> Unit) {
    var call by rememberSaveable { mutableStateOf(station?.callsign.orEmpty()) }
    var ssid by rememberSaveable { mutableStateOf((station?.ssid ?: 0).toString()) }
    val parsed = Ax25Station.parse("${call.trim()}-$ssid")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Eigenes Rufzeichen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = call, onValueChange = { call = it.take(10) }, label = { Text("Rufzeichen") },
                    singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    supportingText = { Text("1–6 Buchstaben oder Ziffern") },
                )
                OutlinedTextField(
                    value = ssid, onValueChange = { ssid = it.take(2) }, label = { Text("SSID (0–15)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = { TextButton(enabled = parsed != null, onClick = { parsed?.let(onSave) }) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun PacketMonitorItem(row: PacketMonitorRow) {
    val time = monitorTime.format(Instant.ofEpochMilli(row.timeMs).atZone(ZoneId.systemDefault()))
    val direction = if (row.sent) "TX · BLE bestätigt" else "RX"
    val ui = row.ui
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("$time · $direction", style = MaterialTheme.typography.labelMedium)
        if (ui == null) {
            Text("KISS-Daten · ${row.body.size} Byte")
            Text(row.body.toHexString(packetHexFormat), style = MaterialTheme.typography.bodySmall)
        } else {
            Text("${ui.source} → ${ui.destination}", style = MaterialTheme.typography.titleSmall)
            if (ui.via.isNotEmpty()) {
                val path = ui.via.joinToString(", ") { if (it.repeated) "${it.station}*" else it.station.toString() }
                Text("Via $path", style = MaterialTheme.typography.bodySmall)
            }
            val pid = ui.pid.toString(16).uppercase().padStart(2, '0')
            Text("UI · PID $pid${if (ui.pollFinal) " · P/F" else ""}", style = MaterialTheme.typography.bodySmall)
            Text(ui.textForMonitor().ifEmpty { "Keine Nutzdaten" })
        }
        HorizontalDivider(Modifier.padding(top = 5.dp))
    }
}

private val monitorTime = DateTimeFormatter.ofPattern("HH:mm:ss")
