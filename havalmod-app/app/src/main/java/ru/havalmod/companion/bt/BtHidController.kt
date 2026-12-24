package ru.havalmod.companion.bt

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors

private fun b(vararg v: Int): ByteArray = ByteArray(v.size) { v[it].toByte() }

@RequiresApi(Build.VERSION_CODES.P)
class BtHidController(private val context: Context) {

    interface Listener {
        fun onHidState(registered: Boolean, device: BluetoothDevice?, message: String)
    }

    var listener: Listener? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private var service: BluetoothHidDevice? = null
    private var connected: BluetoothDevice? = null
    private var pending: BluetoothDevice? = null

    private val adapter: BluetoothAdapter?
        get() = BluetoothAdapter.getDefaultAdapter()

    val isReady: Boolean
        get() = service != null && connected != null

    val connectedName: String?
        get() = connected?.let { safeName(it) }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                service = proxy as BluetoothHidDevice
                register()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            service = null
            connected = null
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            emit(registered, if (registered) "HID зарегистрирован" else "HID не зарегистрирован", null)
            if (registered) {
                val target = pending ?: pluggedDevice
                if (target != null) connectDevice(target)
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connected = device
                    pending = null
                    emit(true, "Подключено: ${safeName(device)}", device)
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (connected == device) connected = null
                    emit(service != null, "Отключено", null)
                }
            }
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice) {
            connected = null
            emit(service != null, "Виртуальный кабель отключён", null)
        }
    }

    fun start() {
        if (adapter == null) {
            emit(false, "Bluetooth недоступен", null)
            return
        }
        try {
            if (service == null) {
                adapter?.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE)
            } else {
                register()
            }
        } catch (e: SecurityException) {
            emit(false, "Нет разрешения Bluetooth", null)
        }
    }

    private fun register() {
        val svc = service ?: return
        try {
            if (!svc.registerApp(SDP, null, null, executor, callback)) {
                emit(false, "Не удалось зарегистрировать HID", null)
            }
        } catch (e: SecurityException) {
            emit(false, "Нет разрешения Bluetooth", null)
        }
    }

    fun connectDevice(device: BluetoothDevice) {
        pending = device
        val svc = service
        if (svc == null) {
            start()
            return
        }
        try {
            svc.connect(device)
        } catch (e: SecurityException) {
            emit(false, "Нет разрешения Bluetooth", null)
        }
    }

    fun disconnect() {
        val svc = service ?: return
        val dev = connected ?: return
        try {
            svc.disconnect(dev)
        } catch (e: SecurityException) {
        }
    }

    private fun sendReport(reportId: Int, data: ByteArray): Boolean {
        val svc = service ?: return false
        val dev = connected ?: return false
        return try {
            svc.sendReport(dev, reportId, data)
        } catch (e: SecurityException) {
            false
        }
    }

    fun sendKey(usage: Int, modifier: Int = 0) {
        sendReport(REPORT_KEYBOARD, byteArrayOf(modifier.toByte(), 0, usage.toByte(), 0, 0, 0, 0, 0))
        sendReport(REPORT_KEYBOARD, ByteArray(8))
    }

    fun typeText(text: String) {
        for (c in text) {
            val pair = charMap[c] ?: continue
            sendKey(pair.first, pair.second)
            sleep(10)
        }
    }

    fun moveMouse(dx: Int, dy: Int) {
        sendReport(REPORT_MOUSE, byteArrayOf(0, dx.coerceIn(-127, 127).toByte(), dy.coerceIn(-127, 127).toByte(), 0))
    }

    fun clickMouse(button: Int) {
        sendReport(REPORT_MOUSE, byteArrayOf(button.toByte(), 0, 0, 0))
        sendReport(REPORT_MOUSE, byteArrayOf(0, 0, 0, 0))
    }

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
        }
    }

    private fun safeName(device: BluetoothDevice): String {
        return try {
            device.name ?: device.address
        } catch (e: SecurityException) {
            device.address
        }
    }

    private fun emit(registered: Boolean, message: String, device: BluetoothDevice?) {
        mainHandler.post {
            listener?.onHidState(registered, device, message)
        }
    }

    companion object {
        private const val REPORT_KEYBOARD = 1
        private const val REPORT_MOUSE = 2

        private val DESCRIPTOR = b(
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00,
            0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x08, 0x81, 0x01, 0x95, 0x05,
            0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05,
            0x91, 0x02, 0x95, 0x01, 0x75, 0x03, 0x91, 0x01,
            0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65,
            0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
            0xC0,
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x02,
            0x09, 0x01, 0xA1, 0x00, 0x05, 0x09, 0x19, 0x01,
            0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03,
            0x75, 0x01, 0x81, 0x02, 0x95, 0x01, 0x75, 0x05,
            0x81, 0x01, 0x05, 0x01, 0x09, 0x30, 0x09, 0x31,
            0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08,
            0x95, 0x03, 0x81, 0x06, 0xC0, 0xC0
        )

        private val SDP = BluetoothHidDeviceAppSdpSettings(
            "M6Mod Remote",
            "Bluetooth keyboard and mouse",
            "HavalMod",
            (BluetoothHidDevice.SUBCLASS1_KEYBOARD.toInt() or BluetoothHidDevice.SUBCLASS1_MOUSE.toInt()).toByte(),
            DESCRIPTOR
        )

        private val charMap: Map<Char, Pair<Int, Int>> = buildMap {
            val lower = "abcdefghijklmnopqrstuvwxyz"
            for ((i, c) in lower.withIndex()) {
                put(c, (0x04 + i) to 0x00)
                put(c.uppercaseChar(), (0x04 + i) to 0x02)
            }
            val digits = "1234567890"
            for ((i, c) in digits.withIndex()) {
                put(c, (0x1E + i) to 0x00)
                put("!@#$%^&*()"[i], (0x1E + i) to 0x02)
            }
            put(' ', 0x2C to 0x00)
            put('\n', 0x28 to 0x00)
            put('-', 0x2D to 0x00)
            put('_', 0x2D to 0x02)
            put('=', 0x2E to 0x00)
            put('+', 0x2E to 0x02)
            put('[', 0x2F to 0x00)
            put('{', 0x2F to 0x02)
            put(']', 0x30 to 0x00)
            put('}', 0x30 to 0x02)
            put('\\', 0x31 to 0x00)
            put('|', 0x31 to 0x02)
            put(';', 0x33 to 0x00)
            put(':', 0x33 to 0x02)
            put('\'', 0x34 to 0x00)
            put('"', 0x34 to 0x02)
            put('`', 0x35 to 0x00)
            put('~', 0x35 to 0x02)
            put(',', 0x36 to 0x00)
            put('<', 0x36 to 0x02)
            put('.', 0x37 to 0x00)
            put('>', 0x37 to 0x02)
            put('/', 0x38 to 0x00)
            put('?', 0x38 to 0x02)
        }
    }
}
