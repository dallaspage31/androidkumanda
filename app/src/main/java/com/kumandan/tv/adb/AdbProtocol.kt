package com.kumandan.tv.adb

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AdbMessage(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val payloadLength: Int,
    val checksum: Int,
    val magic: Int,
    val payload: ByteArray
)

object AdbProtocol {
    const val ADB_HEADER_LENGTH = 24
    const val MAX_PAYLOAD_BYTES = 2 * 1024 * 1024

    const val CMD_SYNC = 0x434e5953
    const val CMD_CNXN = 0x4e584e43
    const val CMD_AUTH = 0x48545541
    const val CMD_OPEN = 0x4e45504f
    const val CMD_OKAY = 0x59414b4f
    const val CMD_CLSE = 0x45534c43
    const val CMD_WRTE = 0x45545257

    const val CONNECT_VERSION = 0x01000000
    const val CONNECT_MAXDATA = 256 * 1024

    const val AUTH_TYPE_TOKEN = 1
    const val AUTH_TYPE_SIGNATURE = 2
    const val AUTH_TYPE_RSA_PUBLIC = 3

    private val CONNECT_PAYLOAD = "host::Kumandan\u0000".toByteArray(Charsets.UTF_8)

    fun payloadChecksum(payload: ByteArray): Int {
        var sum = 0
        for (b in payload) {
            sum += (b.toInt() and 0xFF)
        }
        return sum
    }

    fun validateMessage(msg: AdbMessage): Boolean {
        if (msg.command != (msg.magic xor -1)) return false
        if (msg.payloadLength < 0 || msg.payloadLength > MAX_PAYLOAD_BYTES) return false
        if (msg.payloadLength != msg.payload.size) return false
        if (msg.payloadLength != 0 && payloadChecksum(msg.payload) != msg.checksum) return false
        return true
    }

    fun buildPacket(cmd: Int, arg0: Int, arg1: Int, payload: ByteArray?): ByteArray {
        val data = payload ?: ByteArray(0)
        val buf = ByteBuffer.allocate(ADB_HEADER_LENGTH + data.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(cmd)
        buf.putInt(arg0)
        buf.putInt(arg1)
        buf.putInt(data.size)
        buf.putInt(payloadChecksum(data))
        buf.putInt(cmd xor -1)
        if (data.isNotEmpty()) {
            buf.put(data)
        }
        return buf.array()
    }

    fun generateConnect(): ByteArray {
        return buildPacket(CMD_CNXN, CONNECT_VERSION, CONNECT_MAXDATA, CONNECT_PAYLOAD)
    }

    fun generateAuth(type: Int, data: ByteArray): ByteArray {
        return buildPacket(CMD_AUTH, type, 0, data)
    }

    fun generateOpen(localId: Int, destination: String): ByteArray {
        val raw = (destination + "\u0000").toByteArray(Charsets.UTF_8)
        return buildPacket(CMD_OPEN, localId, 0, raw)
    }

    fun generateWrite(localId: Int, remoteId: Int, data: ByteArray): ByteArray {
        return buildPacket(CMD_WRTE, localId, remoteId, data)
    }

    fun generateOkay(localId: Int, remoteId: Int): ByteArray {
        return buildPacket(CMD_OKAY, localId, remoteId, null)
    }

    fun generateClose(localId: Int, remoteId: Int): ByteArray {
        return buildPacket(CMD_CLSE, localId, remoteId, null)
    }

    fun readMessage(input: InputStream): AdbMessage {
        val header = ByteArray(ADB_HEADER_LENGTH)
        readFully(input, header)

        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = buf.getInt()
        val arg0 = buf.getInt()
        val arg1 = buf.getInt()
        val len = buf.getInt()
        val checksum = buf.getInt()
        val magic = buf.getInt()

        if (cmd != (magic xor -1)) {
            throw IOException("Geçersiz ADB paketi (magic uyuşmazlığı)")
        }
        if (len < 0 || len > MAX_PAYLOAD_BYTES) {
            throw IOException("Geçersiz ADB yük boyutu: $len")
        }

        val payload = if (len > 0) {
            ByteArray(len).also { readFully(input, it) }
        } else {
            ByteArray(0)
        }

        val msg = AdbMessage(cmd, arg0, arg1, len, checksum, magic, payload)
        if (!validateMessage(msg)) {
            throw IOException("ADB checksum doğrulaması başarısız")
        }
        return msg
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val n = input.read(target, offset, target.size - offset)
            if (n < 0) throw IOException("ADB bağlantısı kapandı")
            offset += n
        }
    }
}
