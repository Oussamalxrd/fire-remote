// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import dadb.AdbKeyPair
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Enough of a TV's ADB for the search: the handshake and shell commands. It listens on an address of the
 * computer itself (127.0.0.x), so a real search over real sockets finds it.
 */
class FakeTv(val host: String, port: Int, private val serial: String, private val knowsPhone: Boolean = true) : AutoCloseable {
    private val server = ServerSocket().apply { bind(InetSocketAddress(InetAddress.getByName(host), port)) }
    val port: Int = server.localPort

    /** The kinds of AUTH messages it got: 2 is a signature, 3 the public key (which makes a TV show its prompt). */
    val auth = CopyOnWriteArrayList<Int>()

    init {
        thread(isDaemon = true) {
            while (true) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { s.use { serve(it) } } }
            }
        }
    }

    private fun serve(s: Socket) {
        val inp = DataInputStream(s.getInputStream())
        fun send(cmd: Int, a0: Int, a1: Int, data: ByteArray = ByteArray(0)) {
            val b = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.size).putInt(data.sumOf { it.toInt() and 0xFF }).putInt(cmd.inv()).put(data)
            s.getOutputStream().write(b.array())
            s.getOutputStream().flush()
        }
        while (true) {
            val h = ByteBuffer.wrap(ByteArray(24).also { inp.readFully(it) }).order(ByteOrder.LITTLE_ENDIAN)
            val data = ByteArray(h.getInt(12)).also { inp.readFully(it) }
            when (h.getInt(0)) {
                CNXN -> if (knowsPhone) send(CNXN, 0x01000001, 256 * 1024, "device::features=shell_v2,cmd".toByteArray()) else send(AUTH, 1, 0, ByteArray(20) { 7 })
                AUTH -> {
                    auth.add(h.getInt(4))
                    send(AUTH, 1, 0, ByteArray(20) { 7 })
                }
                OPEN -> {
                    val id = h.getInt(4)
                    val out = "$serial\nAmazon\nAFTMA08C15\nTV $serial\n\n\n".toByteArray()
                    val packets = ByteBuffer.allocate(5 + out.size + 6).order(ByteOrder.LITTLE_ENDIAN)
                        .put(1).putInt(out.size).put(out).put(3).putInt(1).put(0)
                    send(OKAY, 1, id)
                    send(WRTE, 1, id, packets.array())
                    send(CLSE, 1, id)
                }
            }
        }
    }

    override fun close() = server.close()

    companion object {
        private const val CNXN = 0x4e584e43
        private const val AUTH = 0x48545541
        private const val OPEN = 0x4e45504f
        private const val OKAY = 0x59414b4f
        private const val WRTE = 0x45545257
        private const val CLSE = 0x45534c43

        fun key(): Scanner.Key {
            val dir = Files.createTempDirectory("keys").toFile()
            val priv = File(dir, "adbkey")
            val pub = File(dir, "adbkey.pub")
            AdbKeyPair.generate(priv, pub)
            return Scanner.Key(AdbKeyPair.read(priv, pub), Scanner.readPrivateKey(priv)).also { dir.deleteRecursively() }
        }
    }
}
