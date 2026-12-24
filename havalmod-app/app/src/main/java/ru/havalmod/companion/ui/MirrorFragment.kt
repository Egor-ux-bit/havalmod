package ru.havalmod.companion.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment
import ru.havalmod.companion.AppState
import ru.havalmod.companion.R
import kotlin.math.min

class MirrorFragment : Fragment() {

    private val handler = Handler(Looper.getMainLooper())
    private var worker: Thread? = null

    @Volatile
    private var running = false

    @Volatile
    private var bitmap: Bitmap? = null

    private lateinit var image: ImageView
    private lateinit var status: TextView

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_mirror, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        image = view.findViewById(R.id.mirrorImage)
        status = view.findViewById(R.id.mirrorStatus)

        image.setOnTouchListener { v, ev ->
            if (ev.action == MotionEvent.ACTION_UP) {
                val bmp = bitmap
                if (bmp != null && v.width > 0 && v.height > 0) {
                    val vw = v.width.toFloat()
                    val vh = v.height.toFloat()
                    val bw = bmp.width.toFloat()
                    val bh = bmp.height.toFloat()
                    val scale = min(vw / bw, vh / bh)
                    val dw = bw * scale
                    val dh = bh * scale
                    val left = (vw - dw) / 2f
                    val top = (vh - dh) / 2f
                    val x = ev.x
                    val y = ev.y
                    if (x >= left && x <= left + dw && y >= top && y <= top + dh) {
                        val sx = ((x - left) / scale).toInt().coerceIn(0, bmp.width - 1)
                        val sy = ((y - top) / scale).toInt().coerceIn(0, bmp.height - 1)
                        Thread {
                            try {
                                AppState.adb.tap(sx, sy)
                            } catch (e: Exception) {
                            }
                        }.start()
                    }
                }
            }
            true
        }
    }

    override fun onResume() {
        super.onResume()
        start()
    }

    override fun onPause() {
        super.onPause()
        stop()
    }

    private fun start() {
        if (running) return
        running = true
        worker = Thread {
            while (running) {
                try {
                    if (!AppState.adb.isConnected) {
                        post("Нет подключения к ГУ — нажмите «Подключить»")
                    } else {
                        val bytes = AppState.adb.screencap()
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) {
                            bitmap = bmp
                            handler.post {
                                if (isAdded) {
                                    image.setImageBitmap(bmp)
                                    status.text = "Экран ГУ ${bmp.width}×${bmp.height} · нажмите на экран, чтобы коснуться ГУ"
                                }
                            }
                        } else {
                            post("Не удалось декодировать кадр")
                        }
                    }
                } catch (e: Exception) {
                    post("Ошибка: ${e.message ?: e.javaClass.simpleName}")
                }
                try {
                    Thread.sleep(900)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }
        worker?.isDaemon = true
        worker?.start()
    }

    private fun stop() {
        running = false
        worker?.interrupt()
        worker = null
    }

    private fun post(text: String) {
        handler.post {
            if (isAdded) status.text = text
        }
    }
}
