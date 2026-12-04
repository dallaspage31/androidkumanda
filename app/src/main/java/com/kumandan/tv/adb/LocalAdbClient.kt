package com.kumandan.tv.adb

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

class LocalAdbSession(
    private val socket: Socket,
    private val input: InputStream,
    private val output: OutputStream,
    val maxData: Int
) : Closeable {
    private val nextLocalId = AtomicInteger(1)
    private val ioLock = Any()

    fun exec(command: String, timeoutMs: Int = 20_000): String {
        synchronized(ioLock) {
            socket.soTimeout = timeoutMs
            val localId = nextLocalId.getAndIncrement()
            var remoteId = 0
            val outBuffer = ByteArrayOutputStream(512)

            output.write(AdbProtocol.generateOpen(localId, "shell:$command"))
            output.flush()

            while (true) {
                val msg = AdbProtocol.readMessage(input)
                when (msg.command) {
                    AdbProtocol.CMD_OKAY -> {
                        if (msg.arg1 == localId) {
                            remoteId = msg.arg0
                        }
                    }

                    AdbProtocol.CMD_WRTE -> {
                        if (msg.arg1 == localId) {
                            if (remoteId == 0) remoteId = msg.arg0
                            if (outBuffer.size() < MAX_SHELL_OUTPUT_BYTES && msg.payload.isNotEmpty()) {
                                val allowed = (MAX_SHELL_OUTPUT_BYTES - outBuffer.size())
                                    .coerceAtMost(msg.payload.size)
                                outBuffer.write(msg.payload, 0, allowed)
                            }
                            output.write(AdbProtocol.generateOkay(localId, remoteId))
                            output.flush()
                        }
                    }

                    AdbProtocol.CMD_CLSE -> {
                        if (msg.arg1 == localId || (remoteId != 0 && msg.arg0 == remoteId)) {
                            val replyRemote = if (remoteId != 0) remoteId else msg.arg0
                            try {
                                output.write(AdbProtocol.generateClose(localId, replyRemote))
                                output.flush()
                            } catch (_: Throwable) {
                            }
                            break
                        }
                    }
                }
            }
            return String(outBuffer.toByteArray(), Charsets.UTF_8)
        }
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val MAX_SHELL_OUTPUT_BYTES = 256 * 1024
    }
}

object LocalAdbClient {

    fun connect(
        hosts: List<String>,
        port: Int = 5555,
        crypto: AdbCrypto,
        onWaitingForTvAuthPrompt: (() -> Unit)? = null,
        connectTimeoutMs: Int = 2500,
        authTimeoutMs: Int = 45_000
    ): LocalAdbSession {
        var connectedSocket: Socket? = null
        var lastError: Throwable? = null

        for (host in hosts.distinct()) {
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), connectTimeoutMs)
                connectedSocket = s
                break
            } catch (t: Throwable) {
                lastError = t
                try {
                    s.close()
                } catch (_: Throwable) {
                }
            }
        }

        val socket = connectedSocket
            ?: throw IOException(
                "TV yerel ADB portuna (127.0.0.1:$port) bağlanılamadı. " +
                    "Geliştirici Seçenekleri → ADB Hata Ayıklama ayarını açın. (${lastError?.message ?: "Erişilemedi"})"
            )

        try {
            socket.soTimeout = authTimeoutMs
            val input = socket.getInputStream()
            val output = socket.getOutputStream()

            output.write(AdbProtocol.generateConnect())
            output.flush()

            var sentSignature = false
            var sentPublicKey = false

            while (true) {
                val msg = AdbProtocol.readMessage(input)
                when (msg.command) {
                    AdbProtocol.CMD_AUTH -> {
                        if (msg.arg0 != AdbProtocol.AUTH_TYPE_TOKEN) continue
                        val reply = if (!sentSignature) {
                            sentSignature = true
                            AdbProtocol.generateAuth(
                                AdbProtocol.AUTH_TYPE_SIGNATURE,
                                crypto.signAdbToken(msg.payload)
                            )
                        } else if (!sentPublicKey) {
                            sentPublicKey = true
                            onWaitingForTvAuthPrompt?.invoke()
                            AdbProtocol.generateAuth(
                                AdbProtocol.AUTH_TYPE_RSA_PUBLIC,
                                crypto.getAdbPublicKeyPayload()
                            )
                        } else {
                            throw IOException("ADB yetkisi reddedildi veya TV ekranında onaylanmadı.")
                        }
                        output.write(reply)
                        output.flush()
                    }

                    AdbProtocol.CMD_CNXN -> {
                        val maxData = msg.arg1.coerceAtLeast(4096)
                        return LocalAdbSession(socket, input, output, maxData)
                    }
                }
            }
        } catch (t: Throwable) {
            try {
                socket.close()
            } catch (_: Throwable) {
            }
            throw t
        }
    }

    fun <T> runSession(
        hosts: List<String>,
        port: Int = 5555,
        crypto: AdbCrypto,
        onWaitingForTvAuthPrompt: (() -> Unit)? = null,
        block: (LocalAdbSession) -> T
    ): Result<T> {
        return try {
            connect(
                hosts = hosts,
                port = port,
                crypto = crypto,
                onWaitingForTvAuthPrompt = onWaitingForTvAuthPrompt
            ).use { session ->
                Result.success(block(session))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
