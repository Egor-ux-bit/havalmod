package ru.havalmod.companion.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.Fragment
import ru.havalmod.companion.AppState
import ru.havalmod.companion.R

class KeyboardFragment : Fragment() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var modeSpinner: Spinner
    private lateinit var input: EditText
    private lateinit var status: TextView

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_keyboard, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        modeSpinner = view.findViewById(R.id.kbMode)
        input = view.findViewById(R.id.kbInput)
        status = view.findViewById(R.id.kbStatus)

        modeSpinner.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            listOf("ADB — input text", "Bluetooth HID — клавиатура")
        )

        view.findViewById<Button>(R.id.kbSend).setOnClickListener { sendText() }
        view.findViewById<Button>(R.id.kbEnter).setOnClickListener { sendSpecial(66) }
        view.findViewById<Button>(R.id.kbDel).setOnClickListener { sendSpecial(67) }
        view.findViewById<Button>(R.id.kbBack).setOnClickListener { sendSpecial(4) }
        view.findViewById<Button>(R.id.kbHome).setOnClickListener { sendSpecial(3) }
        view.findViewById<Button>(R.id.kbVolUp).setOnClickListener { sendSpecial(24) }
        view.findViewById<Button>(R.id.kbVolDown).setOnClickListener { sendSpecial(25) }
        view.findViewById<Button>(R.id.kbPlay).setOnClickListener { sendSpecial(85) }
        view.findViewById<Button>(R.id.kbMenu).setOnClickListener { sendSpecial(187) }
    }

    private fun useHid(): Boolean = modeSpinner.selectedItemPosition == 1

    private fun sendText() {
        val text = input.text.toString()
        if (text.isEmpty()) return
        val hid = useHid()
        Thread {
            try {
                if (hid) {
                    val ctrl = AppState.ensureHid()
                    if (ctrl == null || !ctrl.isReady) {
                        post("Bluetooth HID не подключён — включите его в «Настройках»")
                        return@Thread
                    }
                    ctrl.typeText(text)
                } else {
                    if (!AppState.adb.isConnected) {
                        post("Нет подключения к ГУ")
                        return@Thread
                    }
                    AppState.adb.text(text)
                }
                post("Отправлено")
                handler.post { if (isAdded) input.text.clear() }
            } catch (e: Exception) {
                post("Ошибка: ${e.message ?: e.javaClass.simpleName}")
            }
        }.start()
    }

    private fun sendSpecial(keyCode: Int) {
        val hid = useHid()
        Thread {
            try {
                if (hid) {
                    val ctrl = AppState.ensureHid()
                    if (ctrl == null || !ctrl.isReady) {
                        post("Bluetooth HID не подключён — включите его в «Настройках»")
                        return@Thread
                    }
                    val usage = hidUsageFor(keyCode)
                    if (usage == null) {
                        post("Эта клавиша доступна только через ADB")
                        return@Thread
                    }
                    ctrl.sendKey(usage)
                } else {
                    if (!AppState.adb.isConnected) {
                        post("Нет подключения к ГУ")
                        return@Thread
                    }
                    AppState.adb.keyevent(keyCode)
                }
            } catch (e: Exception) {
                post("Ошибка: ${e.message ?: e.javaClass.simpleName}")
            }
        }.start()
    }

    private fun hidUsageFor(keyCode: Int): Int? = when (keyCode) {
        66 -> 0x28
        67 -> 0x2A
        4 -> 0x29
        3 -> 0x4A
        else -> null
    }

    private fun post(text: String) {
        handler.post {
            if (isAdded) status.text = text
        }
    }
}
