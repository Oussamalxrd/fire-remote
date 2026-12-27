// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/*
 * Laptop touchpad: Hotspot Watchdog's mouse stream (HotspotWatchdog/API.md, "Touchpad").
 * One signed GET /mouse/stream; after the laptop's 200 the same connection carries 5-byte frames
 * [type][a: int16 BE][b: int16 BE]. Plain Kotlin with no Android classes, so the unit tests can run it.
 */
object PcMouseProto {
    const val MOVE = 1
    const val WHEEL = 2
    const val DOWN = 3
    const val UP = 4
    const val CLICK = 5
    const val PING = 6

    const val LEFT = 1
    const val RIGHT = 2
    const val MIDDLE = 3

    /** Single bytes the laptop sends just before it closes the stream. */
    enum class Bye(val code: Int) { Locked(0x21), Away(0x22), Paused(0x23), Off(0x24), Replaced(0x25) }

    fun bye(code: Int): Bye? = Bye.entries.firstOrNull { it.code == code }

    fun frame(type: Int, a: Int, b: Int = 0): ByteArray {
        val x = a.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        val y = b.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        return byteArrayOf(type.toByte(), (x shr 8).toByte(), x.toByte(), (y shr 8).toByte(), y.toByte())
    }

    /** The request head, signed like every other command (key = phone token). */
    fun request(host: String, port: Int, headers: List<Pair<String, String>>): ByteArray {
        val sb = StringBuilder("GET $PATH HTTP/1.1\r\nHost: $host:$port\r\nUser-Agent: FireRemote\r\n")
        for ((k, v) in headers) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("Connection: keep-alive\r\n\r\n")
        return sb.toString().toByteArray(Charsets.US_ASCII)
    }

    const val PATH = "/mouse/stream"

    /**
     * Reads the answer head byte by byte (nothing past the blank line, which belongs to the stream).
     * Returns the status code; for anything but 200 also the body the laptop sends before closing.
     */
    fun readHead(input: InputStream): Pair<Int, String> {
        val head = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) {
                if (head.size() == 0) throw EOFException("closed without an answer")
                break
            }
            head.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
            if (head.size() > 4096) throw IOException("answer head too long")
        }
        val text = head.toString(Charsets.ISO_8859_1.name())
        val code = text.lineSequence().first().split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("not an HTTP answer")
        if (code == 200) return code to ""
        val length = text.lineSequence().drop(1)
            .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }?.substringAfter(':')?.trim()?.toIntOrNull()
        val body = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (length == null || body.size() < length) {
            val n = input.read(buf)
            if (n < 0) break
            body.write(buf, 0, n)
            if (body.size() > 65_536) break
        }
        return code to body.toString(Charsets.UTF_8.name())
    }
}

/**
 * The live connection. Every event goes through one queue, so order is kept (a click never jumps ahead of the
 * movement before it); the writer merges back-to-back moves and back-to-back scrolls into one frame each.
 * A ping every 5 s keeps the laptop from closing an idle stream (it waits 15 s).
 */
class PcMouseStream(
    private val host: String,
    private val port: Int,
    private val headers: List<Pair<String, String>>,
    private val onEnd: (PcMouseStream, Throwable?, PcMouseProto.Bye?) -> Unit,
) {
    private class Ev(val type: Int, val a: Int, val b: Int)
    private object Stop

    private val queue = LinkedBlockingQueue<Any>()
    private val ended = AtomicBoolean()
    @Volatile private var socket: Socket? = null
    @Volatile var lastPongAt = 0L
        private set

    /** Connects and does the handshake on the calling (IO) thread; throws [PcMouseRefused] or an IO error. */
    fun open() {
        val s = Socket()
        socket = s
        s.tcpNoDelay = true
        s.connect(InetSocketAddress(host, port), 2_500)
        s.soTimeout = 5_000
        val out = BufferedOutputStream(s.getOutputStream(), 1024)
        out.write(PcMouseProto.request(host, port, headers))
        out.flush()
        val input = s.getInputStream()
        val (code, body) = PcMouseProto.readHead(input)
        if (code != 200) {
            runCatching { s.close() }
            throw PcMouseRefused(code, body)
        }
        s.soTimeout = 0
        lastPongAt = System.currentTimeMillis()
        Thread({ writeLoop(out) }, "PcMouse writer").apply { isDaemon = true }.start()
        Thread({ readLoop(input) }, "PcMouse reader").apply { isDaemon = true }.start()
    }

    fun move(x: Int, y: Int) {
        if (x != 0 || y != 0) queue.offer(Ev(PcMouseProto.MOVE, x, y))
    }

    /** In 120ths of a wheel notch; + = up / right, like Windows. */
    fun wheel(v: Int, h: Int) {
        if (v != 0 || h != 0) queue.offer(Ev(PcMouseProto.WHEEL, v, h))
    }

    fun button(button: Int, down: Boolean) {
        queue.offer(Ev(if (down) PcMouseProto.DOWN else PcMouseProto.UP, button, 0))
    }

    fun click(button: Int, count: Int = 1) {
        queue.offer(Ev(PcMouseProto.CLICK, button, count))
    }

    fun close() {
        finish(null, null)
    }

    /** Writes a batch, merging runs of moves and runs of scrolls. The laptop clamps one move to ±1000, one scroll to ±1200. */
    private fun write(out: OutputStream, batch: List<Ev>) {
        var i = 0
        while (i < batch.size) {
            val e = batch[i]
            if (e.type == PcMouseProto.MOVE || e.type == PcMouseProto.WHEEL) {
                var a = 0
                var b = 0
                while (i < batch.size && batch[i].type == e.type) { a += batch[i].a; b += batch[i].b; i++ }
                val limit = if (e.type == PcMouseProto.MOVE) 1000 else 1200
                while (a != 0 || b != 0) {
                    val sa = a.coerceIn(-limit, limit)
                    val sb = b.coerceIn(-limit, limit)
                    out.write(PcMouseProto.frame(e.type, sa, sb))
                    a -= sa
                    b -= sb
                }
            } else {
                out.write(PcMouseProto.frame(e.type, e.a, e.b))
                i++
            }
        }
    }

    private fun writeLoop(out: OutputStream) {
        try {
            val batch = ArrayList<Ev>()
            while (!ended.get()) {
                val first = queue.poll(5, TimeUnit.SECONDS)
                if (first == null) {
                    out.write(PcMouseProto.frame(PcMouseProto.PING, 0))
                    out.flush()
                    continue
                }
                batch.clear()
                var stop = first === Stop
                if (first is Ev) batch += first
                // Everything already waiting goes out in the same packet.
                while (!stop) {
                    val more = queue.poll() ?: break
                    if (more === Stop) stop = true else batch += more as Ev
                }
                write(out, batch)
                out.flush()
                if (stop) return
            }
        } catch (e: Exception) {
            finish(e, null)
        }
    }

    private fun readLoop(input: InputStream) {
        try {
            while (!ended.get()) {
                val b = input.read()
                if (b < 0) { finish(EOFException("laptop closed the touchpad"), null); return }
                if (b == PcMouseProto.PING) { lastPongAt = System.currentTimeMillis(); continue }
                val bye = PcMouseProto.bye(b)
                if (bye != null) { finish(null, bye); return }
            }
        } catch (e: Exception) {
            finish(e, null)
        }
    }

    private fun finish(error: Throwable?, bye: PcMouseProto.Bye?) {
        if (!ended.compareAndSet(false, true)) return
        queue.offer(Stop)
        runCatching { socket?.close() }
        onEnd(this, error, bye)
    }
}

/** The laptop answered the handshake with something other than 200. */
class PcMouseRefused(val code: Int, val body: String) : IOException("HTTP $code: $body")

/**
 * Finger movement → mouse units. Faster swipes travel further, like a laptop touchpad; the remainders carry over
 * so slow movement isn't lost. Scrolling: one [notch] = 120, the Windows wheel unit; remainders carry over too.
 */
class PadMath(private val speed: () -> Float) {
    private var remX = 0f
    private var remY = 0f
    private var remWheelX = 0f
    private var remWheelY = 0f

    fun move(dx: Float, dy: Float): Pair<Int, Int> {
        val dist = kotlin.math.sqrt(dx * dx + dy * dy)
        if (dist == 0f) return 0 to 0
        val f = (1.1f + minOf(dist / 14f, 1.6f)) * speed()
        val mx = dx * f + remX
        val my = dy * f + remY
        val ix = mx.toInt()
        val iy = my.toInt()
        remX = mx - ix
        remY = my - iy
        return ix to iy
    }

    /** Notches (fractions allowed) → whole 120ths. */
    fun wheel(notchesX: Float, notchesY: Float): Pair<Int, Int> {
        val wx = notchesX * 120f + remWheelX
        val wy = notchesY * 120f + remWheelY
        val ix = wx.toInt()
        val iy = wy.toInt()
        remWheelX = wx - ix
        remWheelY = wy - iy
        return ix to iy
    }

    fun reset() {
        remX = 0f; remY = 0f; remWheelX = 0f; remWheelY = 0f
    }
}
