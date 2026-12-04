package com.kumandan.tv.adb

import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

class AdbCrypto(val keyPair: KeyPair) {

    fun signAdbToken(token: ByteArray): ByteArray {
        require(token.size == 20) { "ADB token must be 20 bytes (got ${token.size})" }
        val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyPair.private)
        cipher.update(SIGNATURE_PADDING)
        return cipher.doFinal(token)
    }

    fun getAdbPublicKeyStruct(): ByteArray {
        val pub = keyPair.public as? RSAPublicKey
            ?: throw IllegalStateException("Public key is not an RSAPublicKey")
        return convertRsaPublicKeyToAdbStruct(pub)
    }

    fun getAdbPublicKeyPayload(identity: String = "Kumandan@SonyTV"): ByteArray {
        val structBytes = getAdbPublicKeyStruct()
        val b64 = Base64.getEncoder().encodeToString(structBytes)
        return "$b64 $identity\u0000".toByteArray(Charsets.UTF_8)
    }

    fun saveToDir(keyDir: File) {
        keyDir.mkdirs()
        File(keyDir, PRIVATE_KEY_FILE).writeBytes(keyPair.private.encoded)
        File(keyDir, PUBLIC_KEY_FILE).writeBytes(keyPair.public.encoded)
    }

    companion object {
        const val KEY_LENGTH_BITS = 2048
        const val KEY_LENGTH_BYTES = KEY_LENGTH_BITS / 8
        const val KEY_LENGTH_WORDS = KEY_LENGTH_BYTES / 4
        const val ADB_STRUCT_BYTES = 4 + 4 + (KEY_LENGTH_WORDS * 4) + (KEY_LENGTH_WORDS * 4) + 4 // 524 bytes

        private const val PRIVATE_KEY_FILE = "adb_key.pk8"
        private const val PUBLIC_KEY_FILE = "adb_key.pub"

        // PKCS#1 v1.5 SHA-1 padding prefix for 2048-bit RSA keys (236 bytes + 20 byte SHA-1 = 256 bytes)
        val SIGNATURE_PADDING: ByteArray = ByteArray(236).apply {
            this[0] = 0x00
            this[1] = 0x01
            for (i in 2 until 220) {
                this[i] = 0xFF.toByte()
            }
            this[220] = 0x00
            val digestInfoHeader = byteArrayOf(
                0x30, 0x21, 0x30, 0x09,
                0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a,
                0x05, 0x00, 0x04, 0x14
            )
            System.arraycopy(digestInfoHeader, 0, this, 221, digestInfoHeader.size)
        }

        fun generate(): AdbCrypto {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(KEY_LENGTH_BITS)
            return AdbCrypto(kpg.genKeyPair())
        }

        fun loadOrCreate(keyDir: File): AdbCrypto {
            val privFile = File(keyDir, PRIVATE_KEY_FILE)
            val pubFile = File(keyDir, PUBLIC_KEY_FILE)
            if (privFile.exists() && pubFile.exists()) {
                try {
                    val kf = KeyFactory.getInstance("RSA")
                    val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                    val pub = kf.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
                    return AdbCrypto(KeyPair(pub, priv))
                } catch (_: Throwable) {
                }
            }
            return generate().also { it.saveToDir(keyDir) }
        }

        fun convertRsaPublicKeyToAdbStruct(pubKey: RSAPublicKey): ByteArray {
            val r32 = BigInteger.ZERO.setBit(32)
            var n = pubKey.modulus
            val r = BigInteger.ZERO.setBit(KEY_LENGTH_WORDS * 32)
            var rr = r.modPow(BigInteger.valueOf(2), n)
            val n0inv = n.remainder(r32).modInverse(r32)

            val myN = IntArray(KEY_LENGTH_WORDS)
            val myRr = IntArray(KEY_LENGTH_WORDS)
            for (i in 0 until KEY_LENGTH_WORDS) {
                val rrDiv = rr.divideAndRemainder(r32)
                rr = rrDiv[0]
                myRr[i] = rrDiv[1].toInt()

                val nDiv = n.divideAndRemainder(r32)
                n = nDiv[0]
                myN[i] = nDiv[1].toInt()
            }

            val bbuf = ByteBuffer.allocate(ADB_STRUCT_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            bbuf.putInt(KEY_LENGTH_WORDS)
            bbuf.putInt(n0inv.negate().toInt())
            for (word in myN) bbuf.putInt(word)
            for (word in myRr) bbuf.putInt(word)
            bbuf.putInt(pubKey.publicExponent.toInt())
            return bbuf.array()
        }
    }
}
