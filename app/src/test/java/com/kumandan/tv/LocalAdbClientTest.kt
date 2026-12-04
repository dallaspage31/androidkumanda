package com.kumandan.tv

import com.kumandan.tv.adb.AdbCrypto
import com.kumandan.tv.adb.AdbProtocol
import com.kumandan.tv.adb.LocalAdbClient
import com.kumandan.tv.adb.TvBoosterManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.ServerSocket
import java.nio.file.Files
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher

class LocalAdbClientTest {

    @Test
    fun adbCryptoLoadOrCreatePersistsSameRsaKeyPairAcrossReloads() {
        val tempDir = Files.createTempDirectory("kumandan_adb_crypto_test").toFile()
        try {
            val first = AdbCrypto.loadOrCreate(tempDir)
            val second = AdbCrypto.loadOrCreate(tempDir)

            val pub1 = first.keyPair.public as RSAPublicKey
            val pub2 = second.keyPair.public as RSAPublicKey

            assertEquals(pub1.modulus, pub2.modulus)
            assertEquals(pub1.publicExponent, pub2.publicExponent)
            assertArrayEquals(first.keyPair.public.encoded, second.keyPair.public.encoded)
            assertArrayEquals(first.keyPair.private.encoded, second.keyPair.private.encoded)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun adbCryptoPublicKeyStructAndPayloadFormatAreValid() {
        val crypto = AdbCrypto.generate()

        val structBytes = crypto.getAdbPublicKeyStruct()
        assertEquals(524, structBytes.size)
        assertEquals(AdbCrypto.ADB_STRUCT_BYTES, structBytes.size)

        val payloadBytes = crypto.getAdbPublicKeyPayload("Kumandan@SonyTV")
        val payloadStr = String(payloadBytes, Charsets.UTF_8)

        assertFalse("Base64 payload must not contain CR", payloadStr.contains('\r'))
        assertFalse("Base64 payload must not contain LF", payloadStr.contains('\n'))
        assertTrue(payloadStr.endsWith(" Kumandan@SonyTV\u0000"))

        val base64Part = payloadStr.removeSuffix(" Kumandan@SonyTV\u0000")
        val decodedStruct = java.util.Base64.getDecoder().decode(base64Part)
        assertArrayEquals(structBytes, decodedStruct)
    }

    @Test
    fun adbCryptoSignTokenProducesPkcs1Sha1PaddedSignature() {
        val crypto = AdbCrypto.generate()
        val token = ByteArray(20) { (it + 1).toByte() }

        val signature = crypto.signAdbToken(token)
        assertEquals(256, signature.size)

        val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, crypto.keyPair.public)
        val decrypted = cipher.doFinal(signature)

        assertEquals(256, decrypted.size)
        val expected = AdbCrypto.SIGNATURE_PADDING + token
        assertEquals(256, expected.size)
        assertArrayEquals(expected, decrypted)
    }

    @Test
    fun adbProtocolBuildPacketAndReadMessageRoundTrip() {
        val payload = "shell:getprop ro.product.model\u0000".toByteArray(Charsets.UTF_8)
        val packet = AdbProtocol.buildPacket(
            cmd = AdbProtocol.CMD_OPEN,
            arg0 = 42,
            arg1 = 7,
            payload = payload
        )

        val parsed = AdbProtocol.readMessage(ByteArrayInputStream(packet))
        assertEquals(AdbProtocol.CMD_OPEN, parsed.command)
        assertEquals(42, parsed.arg0)
        assertEquals(7, parsed.arg1)
        assertEquals(payload.size, parsed.payloadLength)
        assertEquals(AdbProtocol.payloadChecksum(payload), parsed.checksum)
        assertEquals(AdbProtocol.CMD_OPEN xor -1, parsed.magic)
        assertArrayEquals(payload, parsed.payload)
        assertTrue(AdbProtocol.validateMessage(parsed))

        // Empty-payload round-trip (OKAY)
        val okayPacket = AdbProtocol.generateOkay(localId = 3, remoteId = 99)
        val parsedOkay = AdbProtocol.readMessage(ByteArrayInputStream(okayPacket))
        assertEquals(AdbProtocol.CMD_OKAY, parsedOkay.command)
        assertEquals(3, parsedOkay.arg0)
        assertEquals(99, parsedOkay.arg1)
        assertEquals(0, parsedOkay.payloadLength)
        assertEquals(0, parsedOkay.payload.size)
        assertTrue(AdbProtocol.validateMessage(parsedOkay))
    }

    @Test
    fun localAdbClientFirstTimePairingFlowAndShellExec() {
        val crypto = AdbCrypto.generate()
        val token1 = ByteArray(20) { (0x10 + it).toByte() }
        val token2 = ByteArray(20) { (0x30 + it).toByte() }
        val serverError = AtomicReference<Throwable?>(null)
        val serverDone = CountDownLatch(1)
        val waitingPromptCount = AtomicInteger(0)

        ServerSocket(0).use { serverSocket ->
            val serverThread = Thread {
                try {
                    serverSocket.accept().use { client ->
                        val input = client.getInputStream()
                        val output = client.getOutputStream()

                        // 1. Expect CNXN from client
                        val cnxn = AdbProtocol.readMessage(input)
                        assertEquals(AdbProtocol.CMD_CNXN, cnxn.command)

                        // 2. Send first AUTH_TYPE_TOKEN
                        output.write(AdbProtocol.generateAuth(AdbProtocol.AUTH_TYPE_TOKEN, token1))
                        output.flush()

                        // 3. Client tries AUTH_TYPE_SIGNATURE first
                        val sigMsg = AdbProtocol.readMessage(input)
                        assertEquals(AdbProtocol.CMD_AUTH, sigMsg.command)
                        assertEquals(AdbProtocol.AUTH_TYPE_SIGNATURE, sigMsg.arg0)
                        assertEquals(256, sigMsg.payload.size)

                        // 4. Reject unknown key by sending second AUTH_TYPE_TOKEN
                        output.write(AdbProtocol.generateAuth(AdbProtocol.AUTH_TYPE_TOKEN, token2))
                        output.flush()

                        // 5. Client sends AUTH_TYPE_RSA_PUBLIC
                        val pubMsg = AdbProtocol.readMessage(input)
                        assertEquals(AdbProtocol.CMD_AUTH, pubMsg.command)
                        assertEquals(AdbProtocol.AUTH_TYPE_RSA_PUBLIC, pubMsg.arg0)
                        assertArrayEquals(crypto.getAdbPublicKeyPayload(), pubMsg.payload)

                        // 6. User approves prompt on TV -> server sends CNXN
                        output.write(
                            AdbProtocol.buildPacket(
                                AdbProtocol.CMD_CNXN,
                                AdbProtocol.CONNECT_VERSION,
                                256 * 1024,
                                "device::ro.product.model=BRAVIA\u0000".toByteArray(Charsets.UTF_8)
                            )
                        )
                        output.flush()

                        // 7. Handle one shell exec: OPEN -> OKAY -> WRTE -> (client OKAY) -> CLSE
                        val openMsg = AdbProtocol.readMessage(input)
                        assertEquals(AdbProtocol.CMD_OPEN, openMsg.command)
                        val localId = openMsg.arg0
                        val remoteId = 501
                        assertEquals(
                            "shell:getprop ro.product.model\u0000",
                            String(openMsg.payload, Charsets.UTF_8)
                        )

                        output.write(AdbProtocol.generateOkay(remoteId, localId))
                        output.write(
                            AdbProtocol.generateWrite(
                                remoteId,
                                localId,
                                "BRAVIA 4K GB\n".toByteArray(Charsets.UTF_8)
                            )
                        )
                        output.flush()

                        val ackOkay = AdbProtocol.readMessage(input)
                        assertEquals(AdbProtocol.CMD_OKAY, ackOkay.command)
                        assertEquals(localId, ackOkay.arg0)
                        assertEquals(remoteId, ackOkay.arg1)

                        output.write(AdbProtocol.generateClose(remoteId, localId))
                        output.flush()

                        val clientClose = AdbProtocol.readMessage(input)
                        assertEquals(AdbProtocol.CMD_CLSE, clientClose.command)
                        assertEquals(localId, clientClose.arg0)
                        assertEquals(remoteId, clientClose.arg1)
                    }
                } catch (t: Throwable) {
                    serverError.set(t)
                } finally {
                    serverDone.countDown()
                }
            }
            serverThread.start()

            val result = LocalAdbClient.runSession(
                hosts = listOf("127.0.0.1"),
                port = serverSocket.localPort,
                crypto = crypto,
                onWaitingForTvAuthPrompt = { waitingPromptCount.incrementAndGet() }
            ) { session ->
                assertEquals(256 * 1024, session.maxData)
                session.exec("getprop ro.product.model")
            }

            assertTrue("Server timed out", serverDone.await(5, TimeUnit.SECONDS))
            if (serverError.get() != null) {
                throw AssertionError("Mock ADB server error", serverError.get())
            }
            assertTrue("Session should succeed: ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals(1, waitingPromptCount.get())
            assertEquals("BRAVIA 4K GB\n", result.getOrThrow())
        }
    }

    @Test
    fun localAdbClientTrustedKeyFastConnectAndMultipleExecs() {
        val crypto = AdbCrypto.generate()
        val token = ByteArray(20) { (0x55 + it).toByte() }
        val serverError = AtomicReference<Throwable?>(null)
        val serverDone = CountDownLatch(1)
        val waitingPromptCount = AtomicInteger(0)

        ServerSocket(0).use { serverSocket ->
            val serverThread = Thread {
                try {
                    serverSocket.accept().use { client ->
                        val input = client.getInputStream()
                        val output = client.getOutputStream()

                        // 1. Expect CNXN
                        val cnxn = AdbProtocol.readMessage(input)
                        assertEquals(AdbProtocol.CMD_CNXN, cnxn.command)

                        // 2. Send AUTH_TYPE_TOKEN
                        output.write(AdbProtocol.generateAuth(AdbProtocol.AUTH_TYPE_TOKEN, token))
                        output.flush()

                        // 3. Expect valid AUTH_TYPE_SIGNATURE
                        val sigMsg = AdbProtocol.readMessage(input)
                        assertEquals(AdbProtocol.CMD_AUTH, sigMsg.command)
                        assertEquals(AdbProtocol.AUTH_TYPE_SIGNATURE, sigMsg.arg0)
                        val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
                        cipher.init(Cipher.DECRYPT_MODE, crypto.keyPair.public)
                        val decrypted = cipher.doFinal(sigMsg.payload)
                        assertArrayEquals(AdbCrypto.SIGNATURE_PADDING + token, decrypted)

                        // 4. Directly grant CNXN (no RSA_PUBLIC round-trip)
                        output.write(
                            AdbProtocol.buildPacket(
                                AdbProtocol.CMD_CNXN,
                                AdbProtocol.CONNECT_VERSION,
                                128 * 1024,
                                "device::trusted\u0000".toByteArray(Charsets.UTF_8)
                            )
                        )
                        output.flush()

                        // 5. Handle two sequential shell commands on the same session
                        val responses = listOf(
                            "shell:echo first\u0000" to listOf("fir", "st\n"),
                            "shell:pm list packages -d\u0000" to listOf("package:tv.samba.ssm\n")
                        )
                        responses.forEachIndexed { idx, (expectedCmd, chunks) ->
                            val openMsg = AdbProtocol.readMessage(input)
                            assertEquals(AdbProtocol.CMD_OPEN, openMsg.command)
                            val localId = openMsg.arg0
                            val remoteId = 700 + idx
                            assertEquals(expectedCmd, String(openMsg.payload, Charsets.UTF_8))

                            output.write(AdbProtocol.generateOkay(remoteId, localId))
                            output.flush()

                            for (chunk in chunks) {
                                output.write(
                                    AdbProtocol.generateWrite(
                                        remoteId,
                                        localId,
                                        chunk.toByteArray(Charsets.UTF_8)
                                    )
                                )
                                output.flush()
                                val ackOkay = AdbProtocol.readMessage(input)
                                assertEquals(AdbProtocol.CMD_OKAY, ackOkay.command)
                                assertEquals(localId, ackOkay.arg0)
                                assertEquals(remoteId, ackOkay.arg1)
                            }

                            output.write(AdbProtocol.generateClose(remoteId, localId))
                            output.flush()
                            val clse = AdbProtocol.readMessage(input)
                            assertEquals(AdbProtocol.CMD_CLSE, clse.command)
                        }
                    }
                } catch (t: Throwable) {
                    serverError.set(t)
                } finally {
                    serverDone.countDown()
                }
            }
            serverThread.start()

            val result = LocalAdbClient.runSession(
                hosts = listOf("127.0.0.1"),
                port = serverSocket.localPort,
                crypto = crypto,
                onWaitingForTvAuthPrompt = { waitingPromptCount.incrementAndGet() }
            ) { session ->
                val out1 = session.exec("echo first")
                val out2 = session.exec("pm list packages -d")
                out1 to out2
            }

            assertTrue("Server timed out", serverDone.await(5, TimeUnit.SECONDS))
            if (serverError.get() != null) {
                throw AssertionError("Mock ADB server error", serverError.get())
            }
            assertTrue("Session should succeed: ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals(0, waitingPromptCount.get())
            assertEquals("first\n" to "package:tv.samba.ssm\n", result.getOrThrow())
        }
    }

    @Test
    fun tvBoosterManagerParsesPackageListCleanly() {
        val raw = """
            
              package:com.a  
            package:com.b
            not-a-package-line
            package:   
              package:tv.samba.ssm
            package:com.a
            
        """.trimIndent() + "\r\npackage:com.c\r\n"

        val parsed = TvBoosterManager.parsePackageList(raw)
        assertEquals(setOf("com.a", "com.b", "tv.samba.ssm", "com.c"), parsed)
        assertTrue(TvBoosterManager.parsePackageList("").isEmpty())
    }
}
