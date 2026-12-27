// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The touchpad stream against a stand-in laptop that checks the signature and the frames like Hotspot Watchdog does. */
class PcMouseTest {
    private val token = "0123456789ab"

    @Test fun frameIsBigEndianAndClamped() {
        assertArrayEquals(byteArrayOf(1, 0, 5, -1, -3), PcMouseProto.frame(PcMouseProto.MOVE, 5, -3))
        assertArrayEquals(byteArrayOf(2, 0x7F, -1, -0x80, 0), PcMouseProto.frame(PcMouseProto.WHEEL, 99_999, -99_999))
    }

    @Test fun headStopsAtBlankLine() {
        val raw = "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray() + byteArrayOf(6)
        val input = ByteArrayInputStream(raw)
        assertEquals(200 to "", PcMouseProto.readHead(input))
        assertEquals(6, input.read())   // the stream's first byte is still there
    }

    @Test fun refusalBody() {
        val body = "refused: laptop locked - unlock it first"
        val raw = "HTTP/1.1 403 Forbidden\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
        assertEquals(403 to body, PcMouseProto.readHead(ByteArrayInputStream(raw.toByteArray())))
    }

    @Test fun padMathCarriesRemainders() {
        val m = PadMath { 1f }
        var sum = 0
        repeat(10) { sum += m.move(0.3f, 0f).first }   // slow movement isn't lost
        assertTrue(sum in 3..4)
        val (h, v) = m.wheel(0f, 0.5f)
        assertEquals(0, h)
        assertEquals(60, v)
        assertEquals(60, m.wheel(0f, 0.5f).second)
    }

    @Test fun streamSignsAndSendsFramesInOrder() {
        ServerSocket(0).use { server ->
            val frames = AtomicReference<List<ByteArray>>()
            val failure = AtomicReference<Throwable>()
            val done = CountDownLatch(1)
            Thread {
                try {
                    server.accept().use { c ->
                        val input = DataInputStream(c.getInputStream())
                        val head = StringBuilder()
                        while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
                        val lines = head.lines()
                        assertEquals("GET /mouse/stream HTTP/1.1", lines[0])
                        val h = lines.drop(1).filter { ':' in it }.associate { it.substringBefore(':') to it.substringAfter(':').trim() }
                        val expected = PcSign.sign(token, "GET", "/mouse/stream", "", h.getValue("X-Ts").toLong(), h.getValue("X-Nonce"))
                        assertEquals(expected, h["X-Sig"])
                        c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
                        val got = mutableListOf<ByteArray>()
                        while (got.size < 6) {
                            val f = ByteArray(5)
                            input.readFully(f)
                            got += f
                            if (f[0].toInt() == PcMouseProto.PING) c.getOutputStream().write(6)
                        }
                        frames.set(got)
                        c.getOutputStream().write(PcMouseProto.Bye.Locked.code)
                        c.getOutputStream().flush()
                        Thread.sleep(200)
                    }
                } catch (t: Throwable) {
                    failure.set(t)
                } finally {
                    done.countDown()
                }
            }.start()

            val ended = CountDownLatch(1)
            val bye = AtomicReference<PcMouseProto.Bye?>()
            val headers = PcSign.headers(token, PcMouseProto.PATH, "", System.currentTimeMillis() / 1000)
            val s = PcMouseStream("127.0.0.1", server.localPort, headers) { _, _, b -> bye.set(b); ended.countDown() }
            s.open()
            s.move(1500, -2)                       // more than one frame may carry: 1000 + 500
            s.button(PcMouseProto.LEFT, true)
            s.move(3, 4)
            s.button(PcMouseProto.LEFT, false)
            s.wheel(120, 0)
            assertTrue(done.await(5, TimeUnit.SECONDS))
            failure.get()?.let { throw it }
            assertTrue(ended.await(5, TimeUnit.SECONDS))
            assertEquals(PcMouseProto.Bye.Locked, bye.get())

            val f = frames.get()
            val types = f.map { it[0].toInt() }
            assertEquals(listOf(1, 1, 3, 1, 4, 2), types)
            fun a(x: ByteArray) = ((x[1].toInt() shl 8) or (x[2].toInt() and 0xFF)).toShort().toInt()
            fun b(x: ByteArray) = ((x[3].toInt() shl 8) or (x[4].toInt() and 0xFF)).toShort().toInt()
            assertEquals(1500, a(f[0]) + a(f[1]))
            assertEquals(-2, b(f[0]) + b(f[1]))
            assertEquals(3, a(f[3])); assertEquals(4, b(f[3]))
            assertEquals(120, a(f[5]))
        }
    }

    @Test fun refusedHandshakeThrows() {
        ServerSocket(0).use { server ->
            Thread {
                server.accept().use { c ->
                    val input = c.getInputStream()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
                    val body = "refused: away mode - send back first"
                    c.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                }
            }.start()
            val s = PcMouseStream("127.0.0.1", server.localPort, emptyList()) { _, _, _ -> }
            try {
                s.open()
                fail("should refuse")
            } catch (e: PcMouseRefused) {
                assertEquals(403, e.code)
                assertEquals(PcKind.Away, PcResult.fromHttp(e.code, e.body, false).kind)
            }
        }
    }
}
