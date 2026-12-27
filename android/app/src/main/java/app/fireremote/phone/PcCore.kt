// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/*
 * The laptop side of Fire Remote: Hotspot Watchdog's phone HTTP API (HotspotWatchdog/API.md).
 * Plain Kotlin with no Android classes, so the unit tests and a desktop JVM can run all of it.
 */

/** HMAC request signing: X-Sig = hex(HMAC-SHA256(key, METHOD|path|query|ts|nonce)). */
object PcSign {
    private val random = SecureRandom()
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    fun sign(key: String, method: String, path: String, query: String, ts: Long, nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256")) }
        return mac.doFinal("$method|$path|$query|$ts|$nonce".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    /** 20 random letters and digits: single use, within the 8–64 the laptop accepts. */
    fun nonce(): String = String(CharArray(20) { ALPHABET[random.nextInt(ALPHABET.length)] })

    fun headers(key: String, path: String, query: String, nowSec: Long, nonce: String = nonce()): List<Pair<String, String>> =
        listOf("X-Ts" to nowSec.toString(), "X-Nonce" to nonce, "X-Sig" to sign(key, "GET", path, query, nowSec, nonce))
}

/** A request line target: the raw path and the raw query, exactly as signed and sent. */
data class PcRequest(val path: String, val query: String) {
    val target get() = if (query.isEmpty()) path else "$path?$query"

    companion object {
        private val simpleWord = Regex("[A-Za-z0-9._:-]+")
        /** The laptop reads at most 8192 chars of the request line; this leaves room for "GET " and " HTTP/1.1". */
        const val MAX_TARGET = 8000

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

        /**
         * One command line → a request. Simple words go in the path (`/sleep/in/30`, readable in the laptop's log);
         * anything else, like clipboard text, goes through `/cmd?c=`. `admin` signs it for `/admin/...`.
         */
        fun of(command: String, admin: Boolean = false, dry: Boolean = false, force: Boolean = false): PcRequest {
            val words = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val flags = buildList {
                if (dry) add("dry=1")
                if (force) add("force=1")
            }
            val prefix = if (admin) "/admin" else ""
            // Clipboard text keeps its exact spacing, so it always goes through /cmd.
            val plain = words.firstOrNull() != "clip" && words.isNotEmpty() && words.all { simpleWord.matches(it) }
            return if (plain) {
                PcRequest(prefix + "/" + words.joinToString("/"), flags.joinToString("&"))
            } else {
                PcRequest("$prefix/cmd", (listOf("c=" + enc(command.trim())) + flags).joinToString("&"))
            }
        }
    }
}

/** What went wrong (or right), so the screen can say what to do about it. */
enum class PcKind {
    Ok, Unreachable, NotOnHotspot, LockedOut, BadToken, BadAdminKey, Clock, Paused, Away, Refused, Busy, Unknown, Failed,
    NotConfigured, TooLong,
}

/** The laptop's answer, or why there wasn't one. [text] is the laptop's own words (without "ok" / "busy: "). */
data class PcResult(val kind: PcKind, val code: Int = 0, val text: String = "") {
    val ok get() = kind == PcKind.Ok

    companion object {
        /** Maps the HTTP code and body from API.md to a kind: 200 ok · 401 auth · 403 refused · 404 unknown · 409 busy · 500 failed. */
        fun fromHttp(code: Int, body: String, admin: Boolean): PcResult {
            val b = body.trim()
            val text = when {
                code == 200 -> b.removePrefix("ok").trimStart('\r', '\n', ' ')
                else -> b.substringAfter(": ", b)
            }
            val kind = when (code) {
                200 -> PcKind.Ok
                401 -> when {
                    "timestamp" in b -> PcKind.Clock
                    admin -> PcKind.BadAdminKey
                    else -> PcKind.BadToken
                }
                403 -> when {
                    "paused" in b -> PcKind.Paused
                    "away" in b -> PcKind.Away
                    else -> PcKind.Refused
                }
                404 -> PcKind.Unknown
                409 -> PcKind.Busy
                else -> PcKind.Failed
            }
            return PcResult(kind, code, text)
        }

        /**
         * No HTTP answer. The laptop closes the connection without a word for phones outside 192.168.137.x and for
         * an IP it is ignoring after 5 wrong admin keys; a refused or timed-out connection means it isn't there.
         */
        fun fromError(e: Throwable, onHotspot: Boolean?): PcResult = when {
            e is EOFException && onHotspot == false -> PcResult(PcKind.NotOnHotspot)
            e is EOFException -> PcResult(PcKind.LockedOut)
            onHotspot == false -> PcResult(PcKind.NotOnHotspot)
            e is ConnectException || e is NoRouteToHostException || e is SocketTimeoutException -> PcResult(PcKind.Unreachable, text = e.message ?: "")
            else -> PcResult(PcKind.Unreachable, text = e.message ?: e.javaClass.simpleName)
        }
    }
}

/**
 * One request per connection, sent once. No retries, no redirects, no favicon, no connection reuse:
 * every signed request has its own nonce, and nothing is ever sent a second time behind the user's back.
 */
object PcHttp {
    class Reply(val code: Int, val body: String)

    fun get(
        host: String, port: Int, req: PcRequest, headers: List<Pair<String, String>>,
        connectMs: Int = 2_500, readMs: Int = 10_000,
    ): Reply {
        Socket().use { s ->
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(host, port), connectMs)
            s.soTimeout = readMs
            val head = StringBuilder()
                .append("GET ").append(req.target).append(" HTTP/1.1\r\n")
                .append("Host: ").append(host).append(':').append(port).append("\r\n")
                .append("User-Agent: FireRemote\r\n")
            for ((k, v) in headers) head.append(k).append(": ").append(v).append("\r\n")
            head.append("Connection: close\r\n\r\n")
            s.getOutputStream().apply {
                write(head.toString().toByteArray(Charsets.US_ASCII))
                flush()
            }
            return parse(readAll(s))
        }
    }

    private fun readAll(s: Socket): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        val input = s.getInputStream()
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > 1_000_000) break
        }
        return out.toByteArray()
    }

    /** Parses "HTTP/1.1 200 OK\r\nheaders\r\n\r\nbody". An empty answer is an [EOFException]. */
    fun parse(raw: ByteArray): Reply {
        if (raw.isEmpty()) throw EOFException("closed without an answer")
        var split = -1
        for (i in 0..raw.size - 4) {
            if (raw[i] == '\r'.code.toByte() && raw[i + 1] == '\n'.code.toByte() && raw[i + 2] == '\r'.code.toByte() && raw[i + 3] == '\n'.code.toByte()) {
                split = i
                break
            }
        }
        val headText = String(raw, 0, if (split < 0) raw.size else split, Charsets.ISO_8859_1)
        val status = headText.lineSequence().first().split(' ')
        val code = status.getOrNull(1)?.toIntOrNull() ?: throw IOException("not an HTTP answer")
        val length = headText.lineSequence().drop(1)
            .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.toIntOrNull()
        val start = if (split < 0) raw.size else split + 4
        val end = if (length != null) minOf(raw.size, start + length) else raw.size
        return Reply(code, String(raw, start, end - start, Charsets.UTF_8))
    }
}

/** `hwd://pair?h=<laptop ip>&p=8765&t=<token>&k=<admin key>` from the tray's Pairing QR. */
data class PcPairing(val host: String, val port: Int, val token: String, val adminKey: String) {
    companion object {
        private val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

        fun parse(text: String): PcPairing? {
            val t = text.trim()
            if (!t.startsWith("hwd://pair?", ignoreCase = true)) return null
            val q = t.substringAfter('?').split('&').mapNotNull {
                val i = it.indexOf('=')
                if (i <= 0) null else it.substring(0, i) to runCatching { URLDecoder.decode(it.substring(i + 1), "UTF-8") }.getOrNull()
            }.toMap()
            val host = q["h"]?.trim().orEmpty()
            val m = ipv4.find(host) ?: return null
            if (m.groupValues.drop(1).any { it.toInt() > 255 }) return null
            val port = q["p"]?.toIntOrNull() ?: 8765
            if (port !in 1..65535) return null
            val token = q["t"].orEmpty()
            if (token.isEmpty() || token.length > 200) return null
            val key = q["k"].orEmpty()
            if (key.length > 200) return null
            return PcPairing(host, port, token, key)
        }
    }
}

/** `/info`: what the status card shows. In away or paused mode the laptop only sends those two fields ([limited]). */
data class PcInfo(
    val locked: Boolean,
    val away: Boolean,
    val pausedUntil: String?,
    val lastInputS: Long?,
    val batteryPercent: Int?,
    val onCharger: Boolean,
    val charging: Boolean,
    val uptimeS: Long?,
    val uptime: String?,
    val hotspotState: String?,
    val upstream: String?,
    val devices: List<Device>,
    val newDevices: List<String>,
    val sleepAt: String?,
    val awakeUntil: String?,
    val pending: String?,
    val bedtime: String?,
    val study: Boolean,
    val limited: Boolean,
    /** The last input came from this phone's touchpad, so nobody is at the laptop. */
    val lastInputPhone: Boolean = false,
    /** null: a Hotspot Watchdog from before the touchpad. */
    val touchpad: Boolean? = null,
) {
    data class Device(val name: String, val ip: String?, val known: Boolean)

    /** Someone used the keyboard or mouse in the last 2 min: sleep would be refused as busy without force. */
    val inUse get() = !lastInputPhone && (lastInputS ?: Long.MAX_VALUE) < 120
    val unknownDevices get() = devices.filter { !it.known }

    companion object {
        fun parse(json: String): PcInfo? {
            val o = runCatching { Json.parse(json) }.getOrNull() as? Map<*, *> ?: return null
            fun s(m: Map<*, *>?, k: String) = (m?.get(k) as? String)?.takeIf { it.isNotEmpty() }
            fun b(m: Map<*, *>?, k: String) = m?.get(k) as? Boolean ?: false
            fun n(m: Map<*, *>?, k: String) = (m?.get(k) as? Number)?.toLong()
            val hs = o["hotspot"] as? Map<*, *>
            val devices = (hs?.get("devices") as? List<*>).orEmpty().mapNotNull { d ->
                val m = d as? Map<*, *> ?: return@mapNotNull null
                Device(s(m, "name") ?: s(m, "ip") ?: "?", s(m, "ip"), b(m, "known"))
            }
            return PcInfo(
                locked = b(o, "locked"),
                away = b(o, "away"),
                pausedUntil = s(o, "phone_paused_until"),
                lastInputS = n(o, "last_input_s"),
                batteryPercent = n(o, "battery_percent")?.toInt(),
                onCharger = b(o, "on_charger"),
                charging = b(o, "charging"),
                uptimeS = n(o, "uptime_s"),
                uptime = s(o, "uptime"),
                hotspotState = s(hs, "state"),
                upstream = s(hs, "upstream"),
                devices = devices,
                newDevices = (o["new_devices"] as? List<*>).orEmpty().mapNotNull { it as? String },
                sleepAt = s(o, "sleep_at"),
                awakeUntil = s(o, "awake_until"),
                pending = s(o, "pending"),
                bedtime = s(o, "bedtime"),
                study = b(o, "study"),
                limited = !o.containsKey("locked"),
                lastInputPhone = b(o, "last_input_phone"),
                touchpad = o["touchpad"] as? Boolean,
            )
        }
    }
}

/** Just enough JSON for /info: objects, arrays, strings, numbers, true/false/null. */
object Json {
    fun parse(text: String): Any? {
        val p = P(text)
        val v = p.value()
        p.ws()
        if (p.i != text.length) throw IllegalArgumentException("trailing text at ${p.i}")
        return v
    }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            if (i >= s.length) throw IllegalArgumentException("unexpected end")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("bad char '$c' at $i")
            }
        }
        fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) throw IllegalArgumentException("bad word at $i")
            i += w.length
            return v
        }
        fun num(): Number {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val t = s.substring(start, i)
            return t.toLongOrNull() ?: t.toDouble()
        }
        fun str(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) throw IllegalArgumentException("open string")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        when (val e = s[i++]) {
                            'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                            'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
        fun obj(): Map<String, Any?> {
            i++
            val m = LinkedHashMap<String, Any?>()
            ws()
            if (s[i] == '}') { i++; return m }
            while (true) {
                ws()
                val k = str()
                ws()
                if (s[i++] != ':') throw IllegalArgumentException("expected : at ${i - 1}")
                m[k] = value()
                ws()
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return m
                    else -> throw IllegalArgumentException("expected , or } at ${i - 1}")
                }
            }
        }
        fun arr(): List<Any?> {
            i++
            val l = ArrayList<Any?>()
            ws()
            if (s[i] == ']') { i++; return l }
            while (true) {
                l.add(value())
                ws()
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return l
                    else -> throw IllegalArgumentException("expected , or ] at ${i - 1}")
                }
            }
        }
    }
}

/** What the phone's power button does (Settings › Laptop). TV first, then the laptop. */
enum class PowerMode(val id: String, val tv: Boolean, val laptop: String?) {
    TV("tv", true, null),
    LAPTOP_SLEEP("pc_sleep", false, "sleep"),
    LAPTOP_HIBERNATE("pc_hibernate", false, "hibernate"),
    LAPTOP_AUTO("pc_auto", false, "auto"),
    BOTH_SLEEP("both_sleep", true, "sleep"),
    BOTH_HIBERNATE("both_hibernate", true, "hibernate"),
    BOTH_AUTO("both_auto", true, "auto"),
    ASK("ask", false, null);

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: TV
    }
}

/** Sleep timer and clipboard input checks, shared by the screen and the share target. */
object PcInput {
    fun minutes(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..720 }

    /** "HH:MM" (24 h) for bedtime / awake until. */
    fun hhmm(h: Int, m: Int) = "%02d:%02d".format(h, m)

    /** The clip command fits on the laptop's request line (and its 10,000-char limit). */
    fun clipFits(text: String) = text.isNotBlank() && text.length <= 10_000 && PcRequest.of("clip $text").target.length <= PcRequest.MAX_TARGET
}
