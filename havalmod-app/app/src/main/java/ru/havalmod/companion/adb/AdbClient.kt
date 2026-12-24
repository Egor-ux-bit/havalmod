package ru.havalmod.companion.adb

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

class AdbException(message: String) : Exception(message)

class AdbClient(private val context: Context) {

    var host: String = "192.168.1.50"
    var port: Int = 5555

    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: OutputStream? = null
    private val nextLocalId = AtomicInteger(1)

    val isConnected: Boolean
        get() = socket?.let { it.isConnected && !it.isClosed } ?: false

    @Synchronized
    fun connect(timeoutMs: Int = 6000) {
        close()
        val s = Socket()
        s.connect(InetSocketAddress(host, port), timeoutMs)
        s.soTimeout = timeoutMs
        socket = s
        input = DataInputStream(s.getInputStream().buffered())
        output = s.getOutputStream()

        writePacket(CMD_CNXN, VERSION, MAX_PAYLOAD, "host::\u0000".toByteArray(Charsets.UTF_8))

        var sentSignature = false
        val deadline = System.currentTimeMillis() + 120_000
        while (true) {
            if (System.currentTimeMillis() > deadline) throw AdbException("Истекло время ожидания ADB")
            val p = readPacket()
            when (p.command) {
                CMD_CNXN -> return
                CMD_AUTH -> {
                    if (p.arg0 == AUTH_TOKEN) {
                        if (!sentSignature) {
                            writePacket(CMD_AUTH, AUTH_SIGNATURE, 0, AdbCrypto.signToken(context, p.data))
                            sentSignature = true
                        } else {
                            val pub = (AdbCrypto.publicKeyForAdb(context) + "\u0000").toByteArray(Charsets.UTF_8)
                            writePacket(CMD_AUTH, AUTH_RSAPUBLICKEY, 0, pub)
                            s.soTimeout = 90_000
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    @Synchronized
    fun close() {
        try {
            socket?.close()
        } catch (e: Exception) {
        }
        socket = null
        input = null
        output = null
    }

    private data class Packet(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    private fun readFully(buf: ByteArray) {
        val i = input ?: throw AdbException("Нет соединения")
        var off = 0
        while (off < buf.size) {
            val n = i.read(buf, off, buf.size - off)
            if (n < 0) throw AdbException("Соединение закрыто")
            off += n
        }
    }

    private fun readPacket(): Packet {
        val header = ByteArray(24)
        readFully(header)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = bb.int
        val a0 = bb.int
        val a1 = bb.int
        val len = bb.int
        bb.int
        bb.int
        if (len < 0 || len > 4 * 1024 * 1024) throw AdbException("Некорректный пакет ADB")
        val data = ByteArray(len)
        if (len > 0) readFully(data)
        return Packet(cmd, a0, a1, data)
    }

    private fun writePacket(command: Int, arg0: Int, arg1: Int, data: ByteArray) {
        val out = output ?: throw AdbException("Нет соединения")
        var checksum = 0
        for (b in data) checksum += b.toInt() and 0xFF
        val h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        h.putInt(command)
        h.putInt(arg0)
        h.putInt(arg1)
        h.putInt(data.size)
        h.putInt(checksum)
        h.putInt(command.inv())
        out.write(h.array())
        if (data.isNotEmpty()) out.write(data)
        out.flush()
    }

    @Synchronized
    private fun execService(service: String, timeoutMs: Int): ByteArray {
        val s = socket ?: throw AdbException("Нет соединения")
        s.soTimeout = timeoutMs
        val localId = nextLocalId.getAndIncrement()
        writePacket(CMD_OPEN, localId, 0, (service + "\u0000").toByteArray(Charsets.UTF_8))
        val buf = ByteArrayOutputStream()
        while (true) {
            val p = readPacket()
            when (p.command) {
                CMD_OKAY -> {
                    // подтверждение открытия потока: arg0 = наш id, arg1 = id устройства
                }
                CMD_WRTE -> {
                    if (p.arg0 == localId) {
                        buf.write(p.data)
                        writePacket(CMD_OKAY, p.arg1, localId, EMPTY)
                    }
                }
                CMD_CLSE -> {
                    if (p.arg0 == localId) return buf.toByteArray()
                }
                else -> Unit
            }
        }
    }

    fun run(command: String, timeoutMs: Int = 8000): String {
        return String(execService("exec:$command", timeoutMs), Charsets.UTF_8)
    }

    fun screencap(): ByteArray {
        val bytes = execService("exec:screencap -p", 20_000)
        if (bytes.isNotEmpty() && bytes[0] == PNG_MAGIC) return bytes
        val shellBytes = execService("shell:screencap -p", 20_000)
        return stripCarriageReturns(shellBytes)
    }

    private fun stripCarriageReturns(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        for (b in bytes) {
            if (b != '\r'.code.toByte()) out.write(b.toInt())
        }
        return out.toByteArray()
    }

    fun screenSize(): Pair<Int, Int>? {
        val out = run("wm size")
        val m = Regex("Physical size:\\s*(\\d+)x(\\d+)").find(out) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    fun keyevent(code: Int) {
        run("input keyevent $code")
    }

    fun tap(x: Int, y: Int) {
        run("input tap $x $y")
    }

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int) {
        run("input swipe $x1 $y1 $x2 $y2 $durationMs")
    }

    fun text(value: String) {
        val cleaned = buildString {
            for (c in value) {
                when {
                    c == ' ' -> append("%s")
                    c.code in 0x21..0x7E -> append(c)
                    else -> Unit
                }
            }
        }
        if (cleaned.isNotEmpty()) run("input text $cleaned")
    }

    companion object {
        private const val CMD_CNXN = 0x4e584e43
        private const val CMD_AUTH = 0x48545541
        private const val CMD_OPEN = 0x4e45504f
        private const val CMD_OKAY = 0x59414b4f
        private const val CMD_CLSE = 0x45534c43
        private const val CMD_WRTE = 0x45545257
        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_RSAPUBLICKEY = 3
        private const val VERSION = 0x01000000
        private const val MAX_PAYLOAD = 4096
        private val EMPTY = ByteArray(0)
        private val PNG_MAGIC: Byte = 0x89.toByte()
    }
}
