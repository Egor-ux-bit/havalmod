package ru.havalmod.companion.adb

import android.content.Context
import android.util.Base64
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec

object AdbCrypto {
    private const val KEY_FILE = "adb_private_key"
    private const val KEY_SIZE_BYTES = 256
    private const val KEY_SIZE_WORDS = 64

    @Volatile
    private var cached: KeyPair? = null

    fun getKeyPair(context: Context): KeyPair {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val file = File(context.filesDir, KEY_FILE)
            var kp: KeyPair? = null
            if (file.exists()) {
                try {
                    val der = Base64.decode(file.readText().trim(), Base64.NO_WRAP)
                    val priv = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der)) as RSAPrivateCrtKey
                    val pub = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(priv.modulus, priv.publicExponent))
                    kp = KeyPair(pub, priv)
                } catch (e: Exception) {
                    kp = null
                }
            }
            if (kp == null) {
                val gen = KeyPairGenerator.getInstance("RSA")
                gen.initialize(2048)
                kp = gen.generateKeyPair()
                file.writeText(Base64.encodeToString(kp.private.encoded, Base64.NO_WRAP))
            }
            cached = kp
            return kp
        }
    }

    fun signToken(context: Context, token: ByteArray): ByteArray {
        val sig = Signature.getInstance("SHA1withRSA")
        sig.initSign(getKeyPair(context).private)
        sig.update(token)
        return sig.sign()
    }

    fun publicKeyForAdb(context: Context): String {
        val pub = getKeyPair(context).public as RSAPublicKey
        val n = pub.modulus
        val e = pub.publicExponent

        val two32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = two32.subtract(n.mod(two32).modInverse(two32)).toInt()

        val r = BigInteger.ONE.shiftLeft(32 * KEY_SIZE_WORDS)
        val rr = r.multiply(r).mod(n)

        val blob = ByteArray(4 + 4 + KEY_SIZE_BYTES + KEY_SIZE_BYTES + 4)
        val bb = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(KEY_SIZE_WORDS)
        bb.putInt(n0inv)
        bb.put(littleEndian(n, KEY_SIZE_BYTES))
        bb.put(littleEndian(rr, KEY_SIZE_BYTES))
        bb.putInt(e.toInt())

        return Base64.encodeToString(blob, Base64.NO_WRAP) + " m6mod@android"
    }

    private fun littleEndian(value: BigInteger, size: Int): ByteArray {
        val be = value.toByteArray()
        val out = ByteArray(size)
        for (i in 0 until size) {
            val idx = be.size - 1 - i
            out[i] = if (idx >= 0) be[idx] else 0
        }
        return out
    }
}
