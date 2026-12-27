// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.net.ConnectException

class PcSignTest {
    // Expected values computed on the laptop with .NET HMACSHA256 (the class Hotspot Watchdog verifies with)
    // and checked with Python's hmac module.
    @Test fun apiMdExample() {
        // API.md: GET|/admin/lock|dry=1|1763582400|k3j4h5g6f7d8
        assertEquals(
            "1dcfffa753d42203c97ec074aadb531f3828d8a779b3e31bc28b05b4e7311d10",
            PcSign.sign("test-token-123", "GET", "/admin/lock", "dry=1", 1763582400, "k3j4h5g6f7d8"),
        )
    }

    @Test fun encodedQueryIsSignedRaw() {
        assertEquals(
            "c62858b2af280ef24307103653d3fce333df28af155bed3d550805348fbd76c1",
            PcSign.sign(
                "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCd", "GET", "/cmd",
                "c=clip%20h%C3%A9llo%20%D9%85%D8%B1%D8%AD%D8%A8%D8%A7&dry=1", 1795120000, "nonceNONCE12",
            ),
        )
    }

    @Test fun headersSignWhatIsSent() {
        val req = PcRequest.of("sleep in 30", dry = true)
        val h = PcSign.headers("tok", req.path, req.query, 1795120000, "abcdefgh12")
        assertEquals(listOf("X-Ts", "X-Nonce", "X-Sig"), h.map { it.first })
        assertEquals(PcSign.sign("tok", "GET", "/sleep/in/30", "dry=1", 1795120000, "abcdefgh12"), h[2].second)
    }

    @Test fun nonceIsFreshAndInRange() {
        val a = PcSign.nonce()
        val b = PcSign.nonce()
        assertNotEquals(a, b)
        assertTrue(a.length in 8..64)
        assertTrue(a.all { it.isLetterOrDigit() })
    }
}

class PcRequestTest {
    @Test fun wordsGoInThePath() {
        assertEquals("/lock", PcRequest.of("lock").target)
        assertEquals("/sleep/in/30", PcRequest.of("sleep in 30").target)
        assertEquals("/bedtime/23:30", PcRequest.of("bedtime 23:30").target)
        assertEquals("/vol/40", PcRequest.of("vol 40").target)
        assertEquals("/admin/lock?dry=1", PcRequest.of("lock", admin = true, dry = true).target)
        assertEquals("/sleep?dry=1&force=1", PcRequest.of("sleep", dry = true, force = true).target)
    }

    @Test fun clipAlwaysUsesCmd() {
        val r = PcRequest.of("clip a+b  c&d")
        assertEquals("/cmd", r.path)
        assertEquals("c=clip+a%2Bb++c%26d", r.query)
        assertEquals("/cmd", PcRequest.of("clip hello").path)
    }

    @Test fun clipLimit() {
        assertTrue(PcInput.clipFits("hello"))
        assertFalse(PcInput.clipFits("   "))
        assertTrue(PcInput.clipFits("x".repeat(7000)))
        assertFalse(PcInput.clipFits("x".repeat(9000)))        // request line over 8000
        assertFalse(PcInput.clipFits("م".repeat(1500)))         // 6 chars each once %-encoded
    }

    @Test fun minutes() {
        assertEquals(45, PcInput.minutes(" 45 "))
        assertNull(PcInput.minutes("0"))
        assertNull(PcInput.minutes("721"))
        assertNull(PcInput.minutes("abc"))
        assertEquals("07:05", PcInput.hhmm(7, 5))
    }
}

class PcResultTest {
    @Test fun httpCodes() {
        val ok = PcResult.fromHttp(200, "ok\ndry run - would lock Windows", false)
        assertTrue(ok.ok)
        assertEquals("dry run - would lock Windows", ok.text)
        assertEquals("", PcResult.fromHttp(200, "ok", false).text)

        val busy = PcResult.fromHttp(409, "busy: laptop in use (last input 0 s ago) - add force=1 to override", false)
        assertEquals(PcKind.Busy, busy.kind)
        assertEquals("laptop in use (last input 0 s ago) - add force=1 to override", busy.text)

        assertEquals(PcKind.BadToken, PcResult.fromHttp(401, "bad token", false).kind)
        assertEquals(PcKind.BadToken, PcResult.fromHttp(401, "bad signature", false).kind)
        assertEquals(PcKind.BadAdminKey, PcResult.fromHttp(401, "bad signature", true).kind)
        assertEquals(PcKind.Clock, PcResult.fromHttp(401, "timestamp outside +-60 s (check the phone clock)", true).kind)
        assertEquals(PcKind.Paused, PcResult.fromHttp(403, "refused: phone remote paused until 20:51", false).kind)
        assertEquals("phone remote paused until 20:51", PcResult.fromHttp(403, "refused: phone remote paused until 20:51", false).text)
        assertEquals(PcKind.Away, PcResult.fromHttp(403, "refused: away mode - send back first", false).kind)
        assertEquals(PcKind.Refused, PcResult.fromHttp(403, "refused: needs the admin key", false).kind)
        assertEquals(PcKind.Unknown, PcResult.fromHttp(404, "unknown: unknown command 'shell' (send help)", false).kind)
        assertEquals(PcKind.Failed, PcResult.fromHttp(500, "failed: usage: vol <0-100>", false).kind)
    }

    @Test fun noAnswer() {
        assertEquals(PcKind.LockedOut, PcResult.fromError(EOFException(), true).kind)
        assertEquals(PcKind.NotOnHotspot, PcResult.fromError(EOFException(), false).kind)
        assertEquals(PcKind.Unreachable, PcResult.fromError(ConnectException("refused"), true).kind)
        assertEquals(PcKind.NotOnHotspot, PcResult.fromError(ConnectException("refused"), false).kind)
        assertEquals(PcKind.Unreachable, PcResult.fromError(ConnectException("refused"), null).kind)
    }

    @Test fun parsesRawHttp() {
        // Content-Length is honoured: bytes after it are ignored.
        val raw = "HTTP/1.1 409 Conflict\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: 12\r\nConnection: close\r\n\r\nbusy: in useEXTRA"
        val r = PcHttp.parse(raw.toByteArray())
        assertEquals(409, r.code)
        assertEquals("busy: in use", r.body)
        val utf = "HTTP/1.1 200 OK\r\nContent-Length: 6\r\n\r\nok\né".toByteArray(Charsets.UTF_8)
        assertEquals("ok\né", PcHttp.parse(utf).body)
    }

    @Test(expected = EOFException::class)
    fun emptyAnswerIsEof() {
        PcHttp.parse(ByteArray(0))
    }
}

class PcInfoTest {
    // A real /info answer from the laptop (19 Nov 2026), MACs as sent.
    private val live = """{"time":"2026-11-19 21:09:41","locked":false,"locked_changed":"2026-11-19 20:55:14","away":false,"phone_paused_until":null,"last_input_s":0,"battery_percent":100,"on_charger":true,"charging":false,"uptime_s":370432,"uptime":"4 d 6 h","app_uptime":"14 min","hotspot":{"state":"On","text":"ON - 2 devices","upstream":"eduroam","restarts_today":0,"devices":[{"name":"Oussama-s-S26","ip":"192.168.137.145","mac":"72:00:ed:03:6e:c7","known":true},{"name":"FireTV","ip":"192.168.137.125","mac":"00:86:21:b6:45:12","known":true}]},"new_devices":[],"sleep_at":null,"awake_until":null,"pending":null,"bedtime":null,"study":false,"autolock_phone":false}"""

    @Test fun live() {
        val i = PcInfo.parse(live)!!
        assertFalse(i.locked)
        assertFalse(i.away)
        assertFalse(i.limited)
        assertNull(i.pausedUntil)
        assertTrue(i.inUse)
        assertEquals(100, i.batteryPercent)
        assertTrue(i.onCharger)
        assertFalse(i.charging)
        assertEquals(370432L, i.uptimeS)
        assertEquals("On", i.hotspotState)
        assertEquals("eduroam", i.upstream)
        assertEquals(listOf("Oussama-s-S26", "FireTV"), i.devices.map { it.name })
        assertTrue(i.unknownDevices.isEmpty())
        assertNull(i.bedtime)
        assertNull(i.sleepAt)
        assertFalse(i.study)
    }

    @Test fun busyEvening() {
        val j = """{"locked":true,"away":false,"phone_paused_until":null,"last_input_s":900,"battery_percent":41,"on_charger":false,"charging":false,
            "uptime_s":3600,"hotspot":{"state":"On","devices":[{"name":"Unknown","ip":"192.168.137.206","mac":"aa:bb","known":false},{"name":"FireTV","ip":"192.168.137.125","mac":"00:86","known":true}]},
            "new_devices":["Unknown (192.168.137.206, aa:bb)"],"sleep_at":"23:41","awake_until":"01:00","pending":"sleep","bedtime":"23:30","study":true}"""
        val i = PcInfo.parse(j)!!
        assertTrue(i.locked)
        assertFalse(i.inUse)
        assertEquals(41, i.batteryPercent)
        assertEquals(listOf("Unknown"), i.unknownDevices.map { it.name })
        assertEquals(1, i.newDevices.size)
        assertEquals("23:41", i.sleepAt)
        assertEquals("01:00", i.awakeUntil)
        assertEquals("23:30", i.bedtime)
        assertEquals("sleep", i.pending)
        assertTrue(i.study)
    }

    @Test fun awayAndPausedAreLimited() {
        val a = PcInfo.parse("""{"away":true,"phone_paused_until":null}""")!!
        assertTrue(a.limited)
        assertTrue(a.away)
        val p = PcInfo.parse("""{"away":false,"phone_paused_until":"20:51"}""")!!
        assertTrue(p.limited)
        assertEquals("20:51", p.pausedUntil)
    }

    @Test fun noBatteryAndEscapes() {
        val i = PcInfo.parse("""{"locked":false,"battery_percent":null,"hotspot":{"devices":[{"name":"Café \"TV\"","known":true}]}}""")!!
        assertNull(i.batteryPercent)
        assertEquals("Café \"TV\"", i.devices[0].name)
    }

    @Test fun garbage() {
        assertNull(PcInfo.parse("ok"))
        assertNull(PcInfo.parse("{\"locked\":"))
        assertNull(PcInfo.parse("[1,2]"))
    }
}

class PcPairingTest {
    @Test fun trayQr() {
        val p = PcPairing.parse("hwd://pair?h=192.168.137.1&p=8765&t=Ab12%2BCd&k=AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCde")!!
        assertEquals("192.168.137.1", p.host)
        assertEquals(8765, p.port)
        assertEquals("Ab12+Cd", p.token)
        assertEquals(43, p.adminKey.length)
    }

    @Test fun rejectsOthers() {
        assertNull(PcPairing.parse("https://example.com/?h=1.2.3.4&t=x"))
        assertNull(PcPairing.parse("hwd://pair?h=evil.example&t=x"))
        assertNull(PcPairing.parse("hwd://pair?h=192.168.137.1&t="))
        assertNull(PcPairing.parse("hwd://pair?h=300.1.1.1&t=x"))
        assertNotNull(PcPairing.parse("hwd://pair?h=192.168.137.1&t=x"))
    }

    @Test fun powerModes() {
        assertEquals(PowerMode.TV, PowerMode.of(null))
        assertEquals(PowerMode.TV, PowerMode.of("nonsense"))
        assertEquals(PowerMode.BOTH_HIBERNATE, PowerMode.of("both_hibernate"))
        assertEquals("hibernate", PowerMode.BOTH_HIBERNATE.laptop)
        assertTrue(PowerMode.BOTH_AUTO.tv)
        assertFalse(PowerMode.LAPTOP_SLEEP.tv)
    }
}
