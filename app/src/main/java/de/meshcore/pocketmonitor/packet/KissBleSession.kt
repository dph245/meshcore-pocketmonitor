package de.meshcore.pocketmonitor.packet

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import de.meshcore.pocketmonitor.ble.CompanionDevice
import de.meshcore.pocketmonitor.ble.writeNotificationSubscription
import de.meshcore.pocketmonitor.ble.writeRequest
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class KissBleStatus(
    val message: String = "Getrennt",
    val active: Boolean = false,
    val ready: Boolean = false,
    val sending: Boolean = false,
    val error: Boolean = false,
)

/** Main-thread, single-client GATT session. KISS has no firmware TX acknowledgements. */
@SuppressLint("MissingPermission") // The activity requests Bluetooth permissions.
internal class KissBleSession(
    private val context: Context,
    private val onReceive: (ByteArray) -> Unit,
    private val onWritten: (ByteArray) -> Unit,
    private val onClosed: () -> Unit,
) : BluetoothGattCallback() {
    private enum class Phase { CONNECTING, DISCOVERING, SUBSCRIBING, READY }

    private val handler = Handler(Looper.getMainLooper())
    private val decoder = Kiss.Decoder()
    private val mutableStatus = MutableStateFlow(KissBleStatus())
    val status = mutableStatus.asStateFlow()
    private var gatt: BluetoothGatt? = null
    private var input: BluetoothGattCharacteristic? = null
    private var output: BluetoothGattCharacteristic? = null
    private var phase = Phase.CONNECTING
    private var timeout: Runnable? = null
    private var pending: Write? = null
    private var peer = ""

    private class Write(val body: ByteArray, val wire: ByteArray) {
        var offset = 0
    }

    fun connect(target: CompanionDevice) {
        if (gatt != null) return
        peer = target.name
        phase = Phase.CONNECTING
        guarded {
            update("Verbinde mit $peer …", 20_000)
            gatt = target.device.connectGatt(
                context, false, this, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler,
            )
            if (gatt == null) close("BLE-Verbindung konnte nicht gestartet werden.", error = true)
        }
    }

    fun disconnect() = close("Getrennt")

    fun send(body: ByteArray) {
        val link = gatt ?: return
        if (phase != Phase.READY || pending != null) return
        val copy = body.copyOf()
        val write = Write(copy, Kiss.encode(copy))
        pending = write
        guarded { writeNext(link, write) }
    }

    override fun onConnectionStateChange(link: BluetoothGatt, status: Int, newState: Int) = current(link) {
        when {
            status != BluetoothGatt.GATT_SUCCESS -> close("BLE-Verbindung beendet (GATT $status).", error = true)
            newState == BluetoothProfile.STATE_DISCONNECTED -> close("BLE-Gerät hat getrennt.")
            newState == BluetoothProfile.STATE_CONNECTED && phase == Phase.CONNECTING -> {
                phase = Phase.DISCOVERING
                update("Suche KISS-GATT-Dienst …", 15_000)
                if (!link.discoverServices()) close("GATT-Dienstsuche konnte nicht gestartet werden.", error = true)
            }
        }
    }

    override fun onServicesDiscovered(link: BluetoothGatt, status: Int) = current(link) {
        if (phase != Phase.DISCOVERING) return@current
        if (status != BluetoothGatt.GATT_SUCCESS) {
            close("GATT-Dienstsuche fehlgeschlagen (GATT $status).", error = true)
            return@current
        }
        val service = link.getService(SERVICE)
        val rx = service?.getCharacteristic(RX)
        val tx = service?.getCharacteristic(TX)
        val ccc = tx?.getDescriptor(CCC)
        if (rx == null || tx == null || ccc == null ||
            rx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0 ||
            tx.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY == 0
        ) {
            close("KISS-GATT-Dienst fehlt. ZInkPacket mit BLE-KISS wählen.", error = true)
            return@current
        }
        input = rx
        output = tx
        phase = Phase.SUBSCRIBING
        update("Aktiviere KISS-Empfang · ggf. BLE-PIN bestätigen …", 60_000)
        if (!link.setCharacteristicNotification(tx, true) || !link.writeNotificationSubscription(ccc)) {
            close("KISS-Empfang konnte nicht aktiviert werden.", error = true)
        }
    }

    override fun onDescriptorWrite(link: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) =
        current(link) {
            if (phase != Phase.SUBSCRIBING || descriptor.characteristic !== output || descriptor.uuid != CCC) {
                return@current
            }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                phase = Phase.READY
                update("KISS verbunden · $peer")
            } else {
                close("KISS-Abo fehlgeschlagen (GATT $status). BLE-Kopplung prüfen.", error = true)
            }
        }

    override fun onCharacteristicWrite(link: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) =
        current(link) {
            val write = pending ?: return@current
            if (characteristic !== input) return@current
            if (status != BluetoothGatt.GATT_SUCCESS) {
                close("BLE-Schreibbestätigung fehlgeschlagen (GATT $status).", error = true)
            } else if (write.offset == write.wire.size) {
                pending = null
                update("KISS verbunden · $peer")
                onWritten(write.body)
            } else {
                writeNext(link, write)
            }
        }

    override fun onCharacteristicChanged(
        link: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray,
    ) = current(link) {
        if (characteristic === output && (phase == Phase.SUBSCRIBING || phase == Phase.READY)) {
            decoder.receive(value, onReceive)
        }
    }

    @Deprecated("Compatibility callback for Android 12 and older")
    @Suppress("DEPRECATION")
    override fun onCharacteristicChanged(link: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        if (Build.VERSION.SDK_INT < 33) {
            characteristic.value?.let { onCharacteristicChanged(link, characteristic, it) }
        }
    }

    private fun writeNext(link: BluetoothGatt, write: Write) {
        val end = minOf(write.wire.size, write.offset + Kiss.BLE_CHUNK_SIZE)
        val chunk = write.wire.copyOfRange(write.offset, end)
        update("Schreibe KISS-Frame …", 10_000)
        if (link.writeRequest(checkNotNull(input), chunk)) {
            write.offset = end
        } else {
            close("BLE-Schreibvorgang konnte nicht gestartet werden.", error = true)
        }
    }

    private fun current(link: BluetoothGatt, action: () -> Unit) {
        if (link === gatt) guarded(action)
    }

    private fun guarded(action: () -> Unit) {
        try {
            action()
        } catch (_: SecurityException) {
            close("Bluetooth-Berechtigung fehlt.", error = true)
        }
    }

    private fun update(message: String, timeoutMs: Long = 0) {
        clearTimeout()
        mutableStatus.value = KissBleStatus(message, active = true, ready = phase == Phase.READY, sending = pending != null)
        if (timeoutMs > 0) {
            timeout = Runnable { close("Zeitüberschreitung bei „$message“", error = true) }
                .also { handler.postDelayed(it, timeoutMs) }
        }
    }

    private fun clearTimeout() {
        timeout?.let(handler::removeCallbacks)
        timeout = null
    }

    private fun close(message: String, error: Boolean = false) {
        clearTimeout()
        val interrupted = pending != null
        pending = null
        input = null
        output = null
        decoder.reset()
        val link = gatt
        gatt = null
        if (link != null) {
            runCatching { link.disconnect() }
            runCatching { link.close() }
        }
        val detail = if (interrupted) " BLE-Übergabe unbestätigt." else ""
        mutableStatus.value = KissBleStatus(message + detail, error = error || interrupted)
        onClosed()
    }

    private companion object {
        val SERVICE: UUID = UUID.fromString("670a10fa-ca81-4c7b-aaf3-8e50150fc5a5")
        val RX: UUID = UUID.fromString("475c74dc-210f-4066-8db5-21980342ad3b")
        val TX: UUID = UUID.fromString("a67b7a21-846c-4251-8321-c1d2dcc35ee4")
        val CCC: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
