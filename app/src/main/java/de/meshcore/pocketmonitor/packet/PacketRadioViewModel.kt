package de.meshcore.pocketmonitor.packet

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import de.meshcore.pocketmonitor.ble.CompanionDevice
import de.meshcore.pocketmonitor.ble.CompanionScanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class PacketScan(
    val devices: List<CompanionDevice> = emptyList(),
    val selected: CompanionDevice? = null,
    val running: Boolean = false,
    val message: String? = null,
)

internal data class PacketMonitorRow(
    val id: Long,
    val timeMs: Long,
    val sent: Boolean,
    val body: ByteArray,
    val ui: Ax25UiFrame?,
)

internal class PacketRadioViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("packet_radio", Context.MODE_PRIVATE)
    private val scanner = CompanionScanner(application)
    private val mutableScan = MutableStateFlow(PacketScan())
    val scan = mutableScan.asStateFlow()

    private val mutableStation = MutableStateFlow(Ax25Station.parse(preferences.getString("station", "").orEmpty()))
    val station = mutableStation.asStateFlow()
    private val mutableRows = MutableStateFlow<List<PacketMonitorRow>>(emptyList())
    val rows = mutableRows.asStateFlow()
    private val mutableDraft = MutableStateFlow("")
    val draft = mutableDraft.asStateFlow()
    private var lastId = 0L
    private val session = KissBleSession(
        application,
        onReceive = { addRow(it, sent = false) },
        onWritten = {
            addRow(it, sent = true)
            mutableDraft.value = ""
        },
    )
    val connection = session.status

    fun startScan() {
        if (connection.value.active) return
        mutableScan.value = PacketScan(running = true)
        scanner.start(
            onDevice = { device ->
                val current = mutableScan.value
                if (current.devices.none { it.address == device.address }) {
                    mutableScan.value = current.copy(devices = current.devices + device)
                }
            },
            onDone = { error ->
                val current = mutableScan.value
                val message = error ?: if (current.devices.isEmpty()) "Keine BLE-Geräte gefunden." else null
                mutableScan.value = current.copy(running = false, message = message)
            },
        )
    }

    fun permissionDenied() {
        mutableScan.value = mutableScan.value.copy(message = "Bluetooth-Berechtigung fehlt.")
    }

    fun stopScan() {
        scanner.stop()
        mutableScan.value = mutableScan.value.copy(running = false)
    }

    fun select(device: CompanionDevice) {
        mutableScan.value = mutableScan.value.copy(selected = device)
    }

    fun connect() {
        val device = mutableScan.value.selected ?: return
        stopScan()
        session.connect(device)
    }

    fun disconnect() = session.disconnect()

    fun saveStation(station: Ax25Station) {
        preferences.edit { putString("station", station.toString()) }
        mutableStation.value = station
    }

    fun editDraft(text: String) {
        if (!connection.value.sending) mutableDraft.value = text
    }

    fun send(destination: Ax25Station) {
        val source = station.value ?: return
        val text = draft.value
        if (text.isNotBlank() && text.encodeToByteArray().size <= Ax25Ui.MAX_TEXT_BYTES) {
            session.send(Ax25Ui.encodeText(source, destination, text))
        }
    }

    override fun onCleared() {
        stopScan()
        disconnect()
    }

    private fun addRow(body: ByteArray, sent: Boolean) {
        val row = PacketMonitorRow(++lastId, System.currentTimeMillis(), sent, body, Ax25Ui.decode(body))
        mutableRows.value = listOf(row) + mutableRows.value.take(199)
    }
}
