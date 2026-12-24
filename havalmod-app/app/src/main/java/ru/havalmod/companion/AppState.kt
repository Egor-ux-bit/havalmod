package ru.havalmod.companion

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import ru.havalmod.companion.adb.AdbClient
import ru.havalmod.companion.bt.BtHidController

object AppState {
    lateinit var appContext: Context

    val prefs: SharedPreferences
        get() = appContext.getSharedPreferences("m6mod", Context.MODE_PRIVATE)

    val adb: AdbClient by lazy {
        AdbClient(appContext).also { client ->
            client.host = prefs.getString("adb_host", "192.168.1.50") ?: "192.168.1.50"
            client.port = prefs.getInt("adb_port", 5555)
        }
    }

    @Volatile
    var screenW: Int = 1280

    @Volatile
    var screenH: Int = 720

    private var hidController: BtHidController? = null

    fun ensureHid(): BtHidController? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        if (hidController == null) hidController = BtHidController(appContext)
        return hidController
    }
}
