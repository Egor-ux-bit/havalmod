package ru.havalmod.companion.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import androidx.fragment.app.Fragment
import ru.havalmod.companion.AppState
import ru.havalmod.companion.R
import kotlin.math.roundToInt

class RemoteFragment : Fragment() {

    private var hidMouse = false
    private lateinit var pad: TouchpadView
    private lateinit var hidMouseSwitch: CheckBox
    private lateinit var remoteStatus: TextView

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_remote, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        pad = view.findViewById(R.id.touchpad)
        hidMouseSwitch = view.findViewById(R.id.hidMouse)
        remoteStatus = view.findViewById(R.id.remoteStatus)

        pad.onTap = { nx, ny ->
            if (hidMouse) {
                clickHidMouse()
            } else {
                val w = AppState.screenW
                val h = AppState.screenH
                val x = (nx * w).toInt().coerceIn(0, w - 1)
                val y = (ny * h).toInt().coerceIn(0, h - 1)
                send { AppState.adb.tap(x, y) }
            }
        }

        pad.onSwipe = { sx, sy, ex, ey ->
            if (!hidMouse) {
                val w = AppState.screenW
                val h = AppState.screenH
                val x1 = (sx * w).toInt().coerceIn(0, w - 1)
                val y1 = (sy * h).toInt().coerceIn(0, h - 1)
                val x2 = (ex * w).toInt().coerceIn(0, w - 1)
                val y2 = (ey * h).toInt().coerceIn(0, h - 1)
                send { AppState.adb.swipe(x1, y1, x2, y2, 300) }
            }
        }

        pad.onMove = { dx, dy ->
            if (hidMouse) {
                val ctrl = AppState.ensureHid()
                if (ctrl != null && ctrl.isReady) {
                    ctrl.moveMouse((dx * SPEED).roundToInt(), (dy * SPEED).roundToInt())
                }
            }
        }

        hidMouseSwitch.isChecked = AppState.prefs.getBoolean("hid_mouse", false)
        hidMouse = hidMouseSwitch.isChecked
        pad.relativeMode = hidMouse
        hidMouseSwitch.setOnCheckedChangeListener { _, checked ->
            hidMouse = checked
            pad.relativeMode = checked
            AppState.prefs.edit().putBoolean("hid_mouse", checked).apply()
            updateStatus()
        }

        view.findViewById<Button>(R.id.btnBack).setOnClickListener { sendKey(KEY_BACK) }
        view.findViewById<Button>(R.id.btnHome).setOnClickListener { sendKey(KEY_HOME) }
        view.findViewById<Button>(R.id.btnMenu).setOnClickListener { sendKey(KEY_APP_SWITCH) }
        view.findViewById<Button>(R.id.btnVolDown).setOnClickListener { sendKey(KEY_VOLUME_DOWN) }
        view.findViewById<Button>(R.id.btnVolUp).setOnClickListener { sendKey(KEY_VOLUME_UP) }
        view.findViewById<Button>(R.id.btnPlayPause).setOnClickListener { sendKey(KEY_MEDIA_PLAY_PAUSE) }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun updateStatus() {
        if (!hidMouse) {
            remoteStatus.text = ""
            return
        }
        val ctrl = AppState.ensureHid()
        remoteStatus.text = if (ctrl != null && ctrl.isReady) {
            "Bluetooth HID: подключено (${ctrl.connectedName})"
        } else {
            "Bluetooth HID не подключён — включите его в «Настройках»"
        }
    }

    private fun clickHidMouse() {
        val ctrl = AppState.ensureHid()
        if (ctrl != null && ctrl.isReady) {
            send { ctrl.clickMouse(1) }
        }
    }

    private fun sendKey(code: Int) {
        send { AppState.adb.keyevent(code) }
    }

    private fun send(block: () -> Unit) {
        Thread {
            try {
                block()
            } catch (e: Exception) {
            }
        }.start()
    }

    companion object {
        const val KEY_HOME = 3
        const val KEY_BACK = 4
        const val KEY_VOLUME_UP = 24
        const val KEY_VOLUME_DOWN = 25
        const val KEY_MEDIA_PLAY_PAUSE = 85
        const val KEY_APP_SWITCH = 187
        private const val SPEED = 1.2f
    }
}
