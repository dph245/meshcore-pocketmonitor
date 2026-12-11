package de.meshcore.pocketmonitor.packet

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
    private val link = Ax25Link()
    private val handler = Handler(Looper.getMainLooper())
    private val timer = Runnable { tickLink() }
    private var linkWrite: Ax25Link.Output? = null
    private var closeBle = false
    private var listening = false
    private val mutableLinkState = MutableStateFlow(link.state)
    val linkState = mutableLinkState.asStateFlow()
    private val mutableListening = MutableStateFlow(false)
    val linkListening = mutableListening.asStateFlow()
    private val session = KissBleSession(application, ::onReceive, ::onWritten, ::onClosed)
    val connection = session.status

    private fun onReceive(body: ByteArray) {
        addRow(body, sent = false)
        val local = station.value ?: return
        if (!connection.value.ready) return
        val frame = Ax25ConnectedFrame.decode(body) ?: return
        link.receive(frame, local, listening, SystemClock.elapsedRealtime())
        updateLink()
    }

    private fun onWritten(body: ByteArray) {
        addRow(body, sent = true)
        val completed = linkWrite
        linkWrite = null
        if (completed == null) {
            mutableDraft.value = ""
        } else {
            link.written(completed, SystemClock.elapsedRealtime())
        }
        updateLink()
    }

    private fun onClosed() {
        closeBle = false
        linkWrite = null
        setListening(false)
        link.transportLost()
        publishLink()
    }

    fun setListening(enabled: Boolean) {
        listening = enabled && connection.value.ready && !closeBle
        mutableListening.value = listening
    }

    fun connectLink(peer: Ax25Station, via: List<Ax25Station>) {
        val local = station.value ?: return
        if (!connection.value.ready || closeBle) return
        link.connect(Ax25Link.Route(local, peer, via))
        updateLink()
    }

    fun sendLink(text: String): Boolean {
        if (!connection.value.ready || closeBle) return false
        val before = link.state
        link.send(text)
        val accepted = link.state != before
        updateLink()
        return accepted
    }

    fun disconnectLink() {
        link.disconnect()
        updateLink()
    }

    private fun tickLink() {
        link.tick(SystemClock.elapsedRealtime())
        updateLink()
    }

    private fun updateLink() {
        publishLink()
        if (!connection.value.ready || connection.value.sending) return
        val output = link.takeOutput()
        if (output != null) {
            linkWrite = output
            session.send(output.frame.encode())
        } else if (closeBle && link.state.phase == Ax25Link.Phase.DOWN) {
            session.disconnect()
        }
    }

    private fun publishLink() {
        mutableLinkState.value = link.state
        handler.removeCallbacks(timer)
        link.deadline?.let { handler.postDelayed(timer, (it - SystemClock.elapsedRealtime()).coerceAtLeast(0)) }
    }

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

    fun disconnect() {
        setListening(false)
        if (link.state.phase == Ax25Link.Phase.DOWN && linkWrite == null) {
            session.disconnect()
        } else {
            closeBle = true
            disconnectLink()
        }
    }

    fun saveStation(station: Ax25Station) {
        if (link.state.phase != Ax25Link.Phase.DOWN) return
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
        session.disconnect()
    }

    private fun addRow(body: ByteArray, sent: Boolean) {
        val row = PacketMonitorRow(++lastId, System.currentTimeMillis(), sent, body, Ax25Ui.decode(body))
        mutableRows.value = listOf(row) + mutableRows.value.take(199)
    }
}
