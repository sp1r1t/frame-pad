package com.marvinformatics.frameremote.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class MouseStatus {
    Off, NoBluetooth, PermissionNeeded, BluetoothOff, Starting, Ready, Connecting, Connected, Unavailable,
}

internal data class MouseHost(val address: String, val name: String)

internal data class BluetoothMouseState(
    val status: MouseStatus = MouseStatus.Off,
    val hosts: List<MouseHost> = emptyList(),
    val selected: String? = null,
    val hasWheel: Boolean = false,
    val keyboardEnabled: Boolean = false,
) {
    val connected get() = status == MouseStatus.Connected
}

/** Registers a Bluetooth HID mouse, optionally with a keyboard, while Frame Pad is visible. */
@RequiresApi(Build.VERSION_CODES.P)
@SuppressLint("MissingPermission") // Registration and reports are gated by hasPermissions().
internal class BluetoothMouse(context: Context) {
    private val app = context.applicationContext
    private val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
    private val store = app.getSharedPreferences("bluetooth_mouse", Context.MODE_PRIVATE)
    private var selected = store.getString("host", null)
    private var keyboardEnabled = store.getBoolean("keyboard_enabled", false)
    private var requested = selected != null
    private var visible = false
    private var listener: BluetoothProfile.ServiceListener? = null
    private var hid: BluetoothHidDevice? = null
    private var registered = false
    private var host: BluetoothDevice? = null
    private var connecting: String? = null
    private var bootMode = false
    private var buttons = 0
    private val handler = Handler(Looper.getMainLooper())
    private val releaseClick = Runnable {
        send(buttons = 0)
        buttons = 0
    }
    private var keys = keyboardReport()
    private val mutableState = MutableStateFlow(
        BluetoothMouseState(selected = selected, keyboardEnabled = keyboardEnabled),
    )
    val state = mutableState.asStateFlow()

    fun onStart() {
        visible = true
        if (requested) start()
    }

    fun onStop() {
        visible = false
        closeProfile()
    }

    fun start() {
        requested = true
        if (!visible) return
        when {
            adapter == null -> update(MouseStatus.NoBluetooth)
            !hasPermissions() -> {
                closeProfile()
                update(MouseStatus.PermissionNeeded)
            }
            !adapter.isEnabled -> {
                closeProfile()
                update(MouseStatus.BluetoothOff)
            }
            registered -> update(connectionStatus())
            listener != null -> Unit
            else -> {
                update(MouseStatus.Starting)
                val serviceListener = object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        val device = proxy as BluetoothHidDevice
                        if (listener !== this) {
                            adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, device)
                            return
                        }
                        hid = device
                        if (!hasPermissions()) {
                            start()
                            return
                        }
                        val sdp = BluetoothHidDeviceAppSdpSettings(
                            "Frame Pad",
                            if (keyboardEnabled) "TV mouse and keyboard" else "TV mouse",
                            "Frame Pad",
                            if (keyboardEnabled) BluetoothHidDevice.SUBCLASS1_COMBO else BluetoothHidDevice.SUBCLASS1_MOUSE,
                            if (keyboardEnabled) MouseDescriptor + KeyboardDescriptor else MouseDescriptor,
                        )
                        if (!device.registerApp(sdp, null, LowLatency, ContextCompat.getMainExecutor(app), callbacks(device))) {
                            unavailable()
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        if (listener === this) unavailable()
                    }
                }
                listener = serviceListener
                if (!adapter.getProfileProxy(app, serviceListener, BluetoothProfile.HID_DEVICE)) unavailable()
            }
        }
    }

    fun refresh() {
        if (requested) start()
    }

    fun setKeyboardEnabled(enabled: Boolean) {
        if (keyboardEnabled == enabled) return
        keyboardEnabled = enabled
        store.edit().putBoolean("keyboard_enabled", enabled).apply()
        if (requested) {
            closeProfile()
            start()
        } else {
            update(MouseStatus.Off)
        }
    }

    fun select(address: String) {
        if (!registered || !hasPermissions()) return
        val device = devices().firstOrNull { it.address == address } ?: return
        selected = address
        store.edit().putString("host", address).apply()
        connectSelected()
    }

    fun turnOff() {
        requested = false
        selected = null
        store.edit().remove("host").apply()
        closeProfile()
        update(MouseStatus.Off)
    }

    fun move(dx: Int, dy: Int) {
        var x = dx
        var y = dy
        while (x != 0 || y != 0) {
            val stepX = x.coerceIn(-127, 127)
            val stepY = y.coerceIn(-127, 127)
            if (!send(x = stepX, y = stepY)) break
            x -= stepX
            y -= stepY
        }
    }

    fun scroll(ticks: Int) {
        if (!bootMode) send(wheel = ticks.coerceIn(-127, 127))
    }

    fun click() = clickButton(1)

    fun rightClick() = clickButton(2)

    private fun clickButton(button: Int) {
        handler.removeCallbacks(releaseClick)
        if (buttons != 0) send(buttons = 0)
        if (send(buttons = button)) handler.postDelayed(releaseClick, 24L)
    }

    private fun keyboardReportId() = if (bootMode) 1 else 3

    private fun send(buttons: Int = this.buttons, x: Int = 0, y: Int = 0, wheel: Int = 0): Boolean {
        val device = host?.takeIf { it.address == selected && hasPermissions() } ?: return false
        val sent = hid?.sendReport(device, reportId(), report(x, y, wheel, buttons)) == true
        if (sent) this.buttons = buttons
        return sent
    }

    private fun reportId() = if (bootMode) 2 else 1

    private fun report(x: Int = 0, y: Int = 0, wheel: Int = 0, buttons: Int = this.buttons): ByteArray =
        if (bootMode) byteArrayOf(buttons.toByte(), x.toByte(), y.toByte())
        else byteArrayOf(buttons.toByte(), x.toByte(), y.toByte(), wheel.toByte())

    private fun callbacks(proxy: BluetoothHidDevice) = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, isRegistered: Boolean) {
            if (hid !== proxy || !hasPermissions()) return
            if (!isRegistered) {
                unavailable()
                return
            }
            registered = true
            host = proxy.connectedDevices.firstOrNull()
            connectSelected()
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            if (hid !== proxy || !registered || !hasPermissions()) return
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    if (selected != null && device.address != selected) {
                        proxy.disconnect(device)
                        return
                    }
                    host = device
                    connecting = null
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host == device) {
                        handler.removeCallbacks(releaseClick)
                        host = null
                        bootMode = false
                        buttons = 0
                        keys = keyboardReport()
                        if (connecting != null && connecting != device.address) {
                            connectSelected()
                            return
                        }
                    }
                    if (connecting == device.address) connecting = null
                }
            }
            update(connectionStatus())
        }

        override fun onSetProtocol(device: BluetoothDevice, protocol: Byte) {
            if (hid !== proxy || (host != null && host != device)) return
            bootMode = protocol == BluetoothHidDevice.PROTOCOL_BOOT_MODE
            update(connectionStatus())
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            if (hid !== proxy || !hasPermissions()) return
            val payload = when {
                type != BluetoothHidDevice.REPORT_TYPE_INPUT -> null
                id.toInt() == reportId() -> report()
                keyboardEnabled && id.toInt() == keyboardReportId() -> keys
                else -> null
            }
            if (payload != null) proxy.replyReport(device, type, id, payload)
            else proxy.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            if (hid !== proxy || !hasPermissions()) return
            if (keyboardEnabled && type == BluetoothHidDevice.REPORT_TYPE_OUTPUT && id.toInt() == keyboardReportId()) {
                // This keyboard has no physical lock LEDs to update.
                proxy.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            } else proxy.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
        }
    }

    private fun connectSelected() {
        connecting = null
        val device = devices().firstOrNull { it.address == selected }
        val current = host
        if (device != null && device != current) {
            val started = if (current != null) hid?.disconnect(current) else hid?.connect(device)
            if (started == true) connecting = device.address
        }
        update(connectionStatus())
    }

    private fun connectionStatus() = when {
        host != null && host?.address == selected -> MouseStatus.Connected
        connecting != null -> MouseStatus.Connecting
        else -> MouseStatus.Ready
    }

    private fun devices(): List<BluetoothDevice> =
        (adapter?.bondedDevices.orEmpty() + listOfNotNull(host)).distinctBy { it.address }

    private fun update(status: MouseStatus) {
        val hosts = if (registered && hasPermissions()) {
            devices().map { MouseHost(it.address, it.name ?: it.address) }.sortedBy { it.name.lowercase() }
        } else emptyList()
        mutableState.value = BluetoothMouseState(
            status, hosts, selected, status == MouseStatus.Connected && !bootMode, keyboardEnabled,
        )
    }

    private fun unavailable() {
        closeProfile()
        update(MouseStatus.Unavailable)
    }

    private fun closeProfile() {
        val proxy = hid
        handler.removeCallbacks(releaseClick)
        if (buttons != 0) send(buttons = 0)
        hid = null
        listener = null
        registered = false
        host = null
        connecting = null
        bootMode = false
        buttons = 0
        keys = keyboardReport()
        if (proxy != null) {
            if (hasPermissions()) proxy.unregisterApp()
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy)
        }
    }

    private fun hasPermissions() = requiredPermissions.all {
        ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        // Ask for the shortest Bluetooth polling interval (11.25 ms) so reports are not held back.
        private val LowLatency = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT, 800, 9, 0, 11250,
            BluetoothHidDeviceAppQosSettings.MAX,
        )
        private fun keyboardReport(modifiers: Int = 0, key: Int = 0): ByteArray =
            byteArrayOf(modifiers.toByte(), 0, key.toByte(), 0, 0, 0, 0, 0)

        val requiredPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        } else emptyArray()

        // HID mouse input report: three buttons and padding, then relative X, Y and wheel.
        private val MouseDescriptor = intArrayOf(
            0x05, 0x01, 0x09, 0x02, 0xa1, 0x01, 0x85, 0x01, 0x09, 0x01, 0xa1, 0x00,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x03, 0x81, 0x02, 0x75, 0x05, 0x95, 0x01, 0x81, 0x03,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7f,
            0x75, 0x08, 0x95, 0x03, 0x81, 0x06, 0xc0, 0xc0,
        ).map(Int::toByte).toByteArray()

        // HID keyboard: modifiers, reserved byte, six keys and a lock LED output report.
        private val KeyboardDescriptor = intArrayOf(
            0x05, 0x01, 0x09, 0x06, 0xa1, 0x01, 0x85, 0x03,
            0x05, 0x07, 0x19, 0xe0, 0x29, 0xe7, 0x15, 0x00, 0x25, 0x01,
            0x75, 0x01, 0x95, 0x08, 0x81, 0x02, 0x75, 0x08, 0x95, 0x01, 0x81, 0x01,
            0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x75, 0x01, 0x95, 0x05, 0x91, 0x02,
            0x75, 0x03, 0x95, 0x01, 0x91, 0x01,
            0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x15, 0x00, 0x25, 0x65,
            0x75, 0x08, 0x95, 0x06, 0x81, 0x00, 0xc0,
        ).map(Int::toByte).toByteArray()
    }
}
