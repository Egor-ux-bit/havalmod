package ru.havalmod.companion.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import org.json.JSONObject
import ru.havalmod.companion.AppState
import ru.havalmod.companion.R
import java.net.HttpURLConnection
import java.net.URL

class SettingsFragment : Fragment() {

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var adbHost: EditText
    private lateinit var adbPort: EditText
    private lateinit var adbStatus: TextView
    private lateinit var srvUrl: EditText
    private lateinit var serialInput: EditText
    private lateinit var codeInput: EditText
    private lateinit var activationStatus: TextView
    private lateinit var hidStatus: TextView
    private lateinit var hidDevices: LinearLayout

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_settings, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adbHost = view.findViewById(R.id.adbHost)
        adbPort = view.findViewById(R.id.adbPort)
        adbStatus = view.findViewById(R.id.adbStatus)
        srvUrl = view.findViewById(R.id.srvUrl)
        serialInput = view.findViewById(R.id.serialInput)
        codeInput = view.findViewById(R.id.codeInput)
        activationStatus = view.findViewById(R.id.activationStatus)
        hidStatus = view.findViewById(R.id.hidStatus)
        hidDevices = view.findViewById(R.id.hidDevices)

        val prefs = AppState.prefs
        adbHost.setText(prefs.getString("adb_host", "192.168.1.50"))
        adbPort.setText(prefs.getInt("adb_port", 5555).toString())
        srvUrl.setText(prefs.getString("server_url", "http://192.168.1.10:8000"))
        serialInput.setText(prefs.getString("serial", ""))
        codeInput.setText(prefs.getString("code", ""))

        view.findViewById<Button>(R.id.saveAdb).setOnClickListener { connectAdb() }
        view.findViewById<Button>(R.id.activateBtn).setOnClickListener { activate() }
        view.findViewById<Button>(R.id.hidStart).setOnClickListener { startHid() }
        view.findViewById<Button>(R.id.hidDiscoverable).setOnClickListener { makeDiscoverable() }

        AppState.ensureHid()?.listener = object : ru.havalmod.companion.bt.BtHidController.Listener {
            override fun onHidState(registered: Boolean, device: BluetoothDevice?, message: String) {
                if (isAdded) hidStatus.text = message
            }
        }
        fillHidDevices()
    }

    private fun connectAdb() {
        val host = adbHost.text.toString().trim()
        val port = adbPort.text.toString().trim().toIntOrNull() ?: 5555
        if (host.isEmpty()) {
            adbStatus.text = "Укажите IP головного устройства"
            return
        }
        AppState.prefs.edit().putString("adb_host", host).putInt("adb_port", port).apply()
        AppState.adb.host = host
        AppState.adb.port = port
        adbStatus.text = "Подключение к $host:$port…"
        Thread {
            try {
                AppState.adb.connect()
                val size = AppState.adb.screenSize()
                if (size != null) {
                    AppState.screenW = size.first
                    AppState.screenH = size.second
                }
                post(adbStatus, "Подключено. Экран ГУ: ${AppState.screenW}×${AppState.screenH}")
            } catch (e: Exception) {
                post(adbStatus, "Не удалось подключиться: ${e.message ?: e.javaClass.simpleName}")
            }
        }.start()
    }

    private fun activate() {
        val base = srvUrl.text.toString().trim().trimEnd('/')
        val serial = serialInput.text.toString().trim()
        val code = codeInput.text.toString().trim().uppercase()
        if (base.isEmpty() || serial.isEmpty() || code.isEmpty()) {
            activationStatus.text = "Заполните адрес сервера, серийный номер и код"
            return
        }
        AppState.prefs.edit()
            .putString("server_url", base)
            .putString("serial", serial)
            .putString("code", code)
            .apply()
        activationStatus.text = "Проверка кода…"
        Thread {
            try {
                val url = URL("$base/api/v1/activate")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                val body = JSONObject()
                    .put("serial", serial)
                    .put("kind", "firmware")
                    .put("code", code)
                    .toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val respCode = conn.responseCode
                val stream = if (respCode in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                conn.disconnect()
                if (respCode in 200..299) {
                    val json = JSONObject(text)
                    val features = json.optJSONArray("features")
                    val list = ArrayList<String>()
                    if (features != null) {
                        for (i in 0 until features.length()) list.add(features.getString(i))
                    }
                    post(activationStatus, "Код принят. Функции: ${list.joinToString(", ")}")
                } else {
                    post(activationStatus, "Код не принят: $text")
                }
            } catch (e: Exception) {
                post(activationStatus, "Ошибка сети: ${e.message ?: e.javaClass.simpleName}")
            }
        }.start()
    }

    private fun startHid() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            hidStatus.text = "Bluetooth HID доступен только на Android 9+"
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val ok = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            if (!ok) {
                requestPermissions(
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                    REQ_BT
                )
                hidStatus.text = "Разрешите доступ к Bluetooth и нажмите ещё раз"
                return
            }
        }
        val ctrl = AppState.ensureHid()
        if (ctrl == null) {
            hidStatus.text = "Bluetooth HID недоступен"
            return
        }
        ctrl.start()
        hidStatus.text = "Регистрация HID…"
        fillHidDevices()
    }

    private fun makeDiscoverable() {
        try {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
        } catch (e: Exception) {
            hidStatus.text = "Не удалось включить видимость"
        }
    }

    private fun fillHidDevices() {
        hidDevices.removeAllViews()
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val bonded: Set<BluetoothDevice>? = try {
            adapter.bondedDevices
        } catch (e: SecurityException) {
            null
        }
        if (bonded.isNullOrEmpty()) {
            val tv = TextView(requireContext())
            tv.text = "Сопряжённых устройств нет — сопрягите телефон с ГУ в настройках Bluetooth"
            tv.setTextColor(ContextCompat.getColor(requireContext(), R.color.muted))
            hidDevices.addView(tv)
            return
        }
        for (device in bonded) {
            val btn = Button(requireContext())
            val name = try {
                device.name ?: device.address
            } catch (e: SecurityException) {
                device.address
            }
            btn.text = "Подключить HID: $name"
            btn.isAllCaps = false
            btn.setOnClickListener {
                AppState.ensureHid()?.connectDevice(device)
                hidStatus.text = "Подключение к $name…"
            }
            hidDevices.addView(btn)
        }
    }

    private fun post(tv: TextView, text: String) {
        handler.post {
            if (isAdded) tv.text = text
        }
    }

    companion object {
        private const val REQ_BT = 101
    }
}
