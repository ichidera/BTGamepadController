package com.btgamepad.controller

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.util.Log
import java.util.UUID

/**
 * Advertises this phone as a BLE HID Gamepad (Human Interface Device over GATT),
 * mirroring the same Report Map used in the original Linux/BlueZ version:
 * 2 bytes buttons (16-bit bitmask) + 1 byte X (signed) + 1 byte Y (signed).
 */
class GamepadHidServer(private val context: Context, private val onLog: (String) -> Unit) {

    companion object {
        private const val TAG = "GamepadHidServer"

        val HID_SERVICE_UUID: UUID = UUID.fromString("00001812-0000-1000-8000-00805f9b34fb")
        val REPORT_MAP_UUID: UUID = UUID.fromString("00002a4b-0000-1000-8000-00805f9b34fb")
        val HID_INFORMATION_UUID: UUID = UUID.fromString("00002a4a-0000-1000-8000-00805f9b34fb")
        val HID_CONTROL_POINT_UUID: UUID = UUID.fromString("00002a4c-0000-1000-8000-00805f9b34fb")
        val REPORT_UUID: UUID = UUID.fromString("00002a4d-0000-1000-8000-00805f9b34fb")
        val CLIENT_CONFIG_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val REPORT_REFERENCE_UUID: UUID = UUID.fromString("00002908-0000-1000-8000-00805f9b34fb")

        // Same descriptor as the Linux version: 16 buttons + signed X/Y axes.
        val HID_REPORT_MAP: ByteArray = byteArrayOf(
            0x05, 0x01,        // Usage Page (Generic Desktop)
            0x09, 0x05,        // Usage (Game Pad)
            0xA1.toByte(), 0x01, // Collection (Application)
            0xA1.toByte(), 0x00, //   Collection (Physical)
            0x05, 0x09,        //     Usage Page (Button)
            0x19, 0x01,        //     Usage Minimum (Button 1)
            0x29, 0x10,        //     Usage Maximum (Button 16)
            0x15, 0x00,        //     Logical Minimum (0)
            0x25, 0x01,        //     Logical Maximum (1)
            0x75, 0x01,        //     Report Size (1)
            0x95.toByte(), 0x10, //     Report Count (16)
            0x81.toByte(), 0x02, //     Input (Data,Var,Abs)
            0x05, 0x01,        //     Usage Page (Generic Desktop)
            0x09, 0x30,        //     Usage (X)
            0x09, 0x31,        //     Usage (Y)
            0x15, 0x81.toByte(), //     Logical Minimum (-127)
            0x25, 0x7F,        //     Logical Maximum (127)
            0x75, 0x08,        //     Report Size (8)
            0x95.toByte(), 0x02, //     Report Count (2)
            0x81.toByte(), 0x02, //     Input (Data,Var,Abs)
            0xC0.toByte(),      //   End Collection
            0xC0.toByte()       // End Collection
        )
    }

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager.adapter
    private var advertiser: BluetoothLeAdvertiser? = null
    private var gattServer: BluetoothGattServer? = null
    private var reportCharacteristic: BluetoothGattCharacteristic? = null
    private val connectedDevices = mutableSetOf<BluetoothDevice>()
    private val subscribedDevices = mutableSetOf<BluetoothDevice>()

    @Volatile var buttonMask: Int = 0
    @Volatile var stickX: Int = 0
    @Volatile var stickY: Int = 0

    @SuppressLint("MissingPermission")
    fun start() {
        val btAdapter = adapter ?: run { onLog("No Bluetooth adapter found"); return }
        if (!btAdapter.isEnabled) { onLog("Bluetooth is disabled"); return }

        gattServer = bluetoothManager.openGattServer(context, gattServerCallback)
        val service = BluetoothGattService(HID_SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        val reportMapChar = BluetoothGattCharacteristic(
            REPORT_MAP_UUID, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ
        ).apply { value = HID_REPORT_MAP }

        val hidInfoChar = BluetoothGattCharacteristic(
            HID_INFORMATION_UUID, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ
        ).apply { value = byteArrayOf(0x11, 0x01, 0x00, 0x02) } // bcdHID 1.11, remote wake + connectable

        val controlPointChar = BluetoothGattCharacteristic(
            HID_CONTROL_POINT_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE
        )

        reportCharacteristic = BluetoothGattCharacteristic(
            REPORT_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ
        ).apply {
            value = byteArrayOf(0, 0, 0, 0)
            addDescriptor(
                BluetoothGattDescriptor(
                    CLIENT_CONFIG_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                ).apply { value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE }
            )
            addDescriptor(
                BluetoothGattDescriptor(
                    REPORT_REFERENCE_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ
                ).apply { value = byteArrayOf(0x00, 0x01) } // Report ID 0, Type = Input
            )
        }

        service.addCharacteristic(reportMapChar)
        service.addCharacteristic(hidInfoChar)
        service.addCharacteristic(controlPointChar)
        service.addCharacteristic(reportCharacteristic)

        gattServer?.addService(service)

        advertiser = btAdapter.bluetoothLeAdvertiser
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .build()

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .addServiceUuid(android.os.ParcelUuid(HID_SERVICE_UUID))
            .build()

        btAdapter.name = "Phone Gamepad"
        advertiser?.startAdvertising(settings, data, advertiseCallback)
        onLog("Starting BLE advertising as 'Phone Gamepad'...")
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        advertiser?.stopAdvertising(advertiseCallback)
        gattServer?.close()
    }

    /** Push the current button/stick state to every subscribed device. Returns how many were notified. */
    @SuppressLint("MissingPermission")
    fun pushReport(): Int {
        val chr = reportCharacteristic ?: return 0
        val x = stickX.coerceIn(-127, 127)
        val y = stickY.coerceIn(-127, 127)
        val report = byteArrayOf(
            (buttonMask and 0xFF).toByte(),
            ((buttonMask shr 8) and 0xFF).toByte(),
            x.toByte(),
            y.toByte()
        )
        chr.value = report
        var count = 0
        // Fall back to connectedDevices if nothing has subscribed yet, so we still
        // attempt delivery (and can see in logs whether that silently fails too).
        val targets = if (subscribedDevices.isNotEmpty()) subscribedDevices else connectedDevices
        for (device in targets) {
            val ok = gattServer?.notifyCharacteristicChanged(device, chr, false) ?: false
            if (ok) count++
        }
        return count
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            onLog("Advertising started successfully.")
        }
        override fun onStartFailure(errorCode: Int) {
            onLog("Advertising FAILED, error code: $errorCode")
            Log.e(TAG, "Advertise failed: $errorCode")
        }
    }

    private val gattServerCallback = object : BluetoothGattServerCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedDevices.add(device)
                onLog("Connected: ${device.address}")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectedDevices.remove(device)
                onLog("Disconnected: ${device.address}")
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic
        ) {
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, characteristic.value)
        }

        override fun onDescriptorReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor
        ) {
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, descriptor.value)
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray
        ) {
            descriptor.value = value
            if (descriptor.uuid == CLIENT_CONFIG_UUID) {
                val enabled = value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                if (enabled) {
                    subscribedDevices.add(device)
                } else {
                    subscribedDevices.remove(device)
                }
                onLog("CCCD write from ${device.address}: notifications ${if (enabled) "ENABLED" else "disabled"}")
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray
        ) {
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            }
        }
    }
}
