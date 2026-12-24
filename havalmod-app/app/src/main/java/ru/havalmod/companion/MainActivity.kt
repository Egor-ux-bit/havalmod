package ru.havalmod.companion

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import ru.havalmod.companion.ui.KeyboardFragment
import ru.havalmod.companion.ui.MirrorFragment
import ru.havalmod.companion.ui.RemoteFragment
import ru.havalmod.companion.ui.SettingsFragment

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var statusText: TextView
    private lateinit var connectButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppState.appContext = applicationContext
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        connectButton = findViewById(R.id.connectButton)

        connectButton.setOnClickListener { connect() }

        val nav = findViewById<BottomNavigationView>(R.id.bottomNav)
        nav.setOnItemSelectedListener { item ->
            val fragment: Fragment = when (item.itemId) {
                R.id.nav_mirror -> MirrorFragment()
                R.id.nav_remote -> RemoteFragment()
                R.id.nav_keyboard -> KeyboardFragment()
                else -> SettingsFragment()
            }
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, fragment)
                .commit()
            true
        }

        if (savedInstanceState == null) {
            nav.selectedItemId = R.id.nav_mirror
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                    100
                )
            }
        }

        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun connect() {
        val client = AppState.adb
        statusText.text = "Подключение к ${client.host}:${client.port}…"
        connectButton.isEnabled = false
        Thread {
            try {
                client.connect()
                val size = client.screenSize()
                if (size != null) {
                    AppState.screenW = size.first
                    AppState.screenH = size.second
                }
                handler.post {
                    refreshStatus()
                    connectButton.isEnabled = true
                }
            } catch (e: Exception) {
                handler.post {
                    statusText.text = "Нет связи: ${e.message ?: e.javaClass.simpleName}"
                    connectButton.isEnabled = true
                }
            }
        }.start()
    }

    private fun refreshStatus() {
        val client = AppState.adb
        if (client.isConnected) {
            statusText.text = "ГУ подключено · ${client.host} · ${AppState.screenW}×${AppState.screenH}"
        } else {
            statusText.text = "Не подключено · ${client.host}:${client.port}"
        }
    }
}
