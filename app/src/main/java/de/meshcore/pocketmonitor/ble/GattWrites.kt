package de.meshcore.pocketmonitor.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothStatusCodes
import android.os.Build

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal fun BluetoothGatt.writeRequest(characteristic: BluetoothGattCharacteristic, bytes: ByteArray): Boolean {
    val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    return if (Build.VERSION.SDK_INT >= 33) {
        writeCharacteristic(characteristic, bytes, type) == BluetoothStatusCodes.SUCCESS
    } else {
        characteristic.writeType = type
        characteristic.value = bytes
        writeCharacteristic(characteristic)
    }
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal fun BluetoothGatt.writeNotificationSubscription(descriptor: BluetoothGattDescriptor): Boolean {
    val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
    return if (Build.VERSION.SDK_INT >= 33) {
        writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
    } else {
        descriptor.value = value
        writeDescriptor(descriptor)
    }
}
