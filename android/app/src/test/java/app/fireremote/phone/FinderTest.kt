// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding a TV again: when to search, how long to wait for an answer, and who it is that answers. */
class FinderTest {
    // ------------------------------------------------------------------ when to search

    /** Runs the connection loop's timing on paper: 4 s to try the old address, 4 s to search. Gives the time the TV is found. */
    private fun foundAt(upAt: Long): Long? {
        val plan = FindPlan()
        var now = 0L
        var backoff = 1_000L
        while (now < 3_600_000) {
            now += 4_000
            if (plan.due(now)) {
                val up = upAt <= now
                now += 4_000
                if (up) return now
                plan.searched(now)
            }
            now += minOf(backoff, plan.waitMs(now).coerceAtLeast(500))
            backoff = minOf(backoff * 2, 15_000)
        }
        return null
    }

    @Test fun aMovedTvIsFoundAtOnce() = assertEquals(8_000L, foundAt(0))

    @Test fun aTvThatIsStillStartingIsFound() {
        for (seconds in listOf(5, 20, 60, 90)) {
            val at = foundAt(seconds * 1_000L)
            assertTrue("up after $seconds s, found at $at", at != null && at <= seconds * 1_000L + 32_000)
        }
        val late = foundAt(1_800_000)
        assertTrue("up after half an hour, found at $late", late != null && late <= 1_800_000 + 32_000)
    }

    @Test fun thePausesGrowAndStartOver() {
        val plan = FindPlan()
        var last = 0L
        repeat(10) {
            plan.searched(1_000)
            val pause = plan.waitMs(1_000)
            assertFalse(plan.due(1_000))
            assertTrue(pause >= last && pause in 5_000..20_000)
            last = pause
        }
        assertEquals(20_000L, last)
        assertTrue(plan.due(21_000))
        plan.restart()
        assertTrue(plan.due(1_000))
    }

    // ------------------------------------------------------------------ how long to wait

    /** A network where one address needs [answersAfter] ms and the others never answer. */
    private fun network(spot: Spot, answersAfter: Long): Dial = { spots, timeoutMs, onOpen ->
        if (spot in spots && answersAfter <= timeoutMs) {
            Thread.sleep(answersAfter)
            onOpen(spot)
            Thread.sleep(timeoutMs - answersAfter)
            spots - spot
        } else {
            Thread.sleep(timeoutMs)
            spots
        }
    }

    private fun search(subnets: List<String>, dial: Dial, look: (Spot) -> Spot? = { it }): Pair<List<Spot>, Long> {
        val out = ArrayList<Spot>()
        val start = System.nanoTime()
        runBlocking { Finder.find(subnets, listOf(5555, 5560), look, dial) { out.add(it); false } }
        return out to (System.nanoTime() - start) / 1_000_000
    }

    @Test fun aStickThatIsWakingUpIsFound() {
        val tv = "192.168.1.50" to 5555
        for (ms in listOf(100L, 600L, 1_500L, 2_500L)) {
            assertEquals("answers after $ms ms", listOf(tv), search(listOf("192.168.1"), network(tv, ms)).first)
        }
    }

    @Test fun searchStaysUnderEightSeconds() {
        val tv = "10.0.2.9" to 5555
        val three = listOf("192.168.1", "192.168.137", "10.0.2")
        val (found, ms) = search(three, network(tv, 900))
        assertEquals(listOf(tv), found)
        assertTrue("three networks took $ms ms", ms < 8_000)
        // A device that takes the connection and then says nothing doesn't hold up the search.
        val (_, stuck) = search(three, network(tv, 900)) { Thread.sleep(20_000); it }
        assertTrue("with a stuck device $stuck ms", stuck < 8_000)
    }

    @Test fun resultsComeAsTheyAnswer() {
        val tv = "192.168.1.50" to 5555
        val start = System.nanoTime()
        var first = 0L
        runBlocking {
            Finder.find(listOf("192.168.1"), listOf(5555), { it }, network(tv, 100)) { first = (System.nanoTime() - start) / 1_000_000; false }
        }
        assertTrue("the TV was shown after $first ms", first in 100..700)
    }

    // ------------------------------------------------------------------ who answers (real sockets on this computer)

    private val key = FakeTv.key()
    private fun saved(host: String, port: Int, serial: String) = Device("a1", "Living room", host, port, serial, kind = DeviceKind.FireTv)

    @Test fun findsTheSavedTvAndNotTheOthers() {
        FakeTv("127.0.0.77", 0, "MINE").use { mine ->
            FakeTv("127.0.0.20", mine.port, "OTHER").use {
                FakeTv("127.0.0.30", mine.port, "LOCKED", knowsPhone = false).use { locked ->
                    val d = saved("127.0.0.20", mine.port, "MINE")   // OTHER has MINE's old address
                    val start = System.nanoTime()
                    assertEquals("127.0.0.77", runBlocking { Scanner.findAgain(listOf("127.0.0"), d, key) { Saved(listOf(d), d.id) } })
                    assertTrue((System.nanoTime() - start) / 1_000_000 < 8_000)
                    assertFalse("the phone's key was offered to someone else's TV", 3 in locked.auth)
                }
            }
        }
    }

    /** Only a device that is there and asks counts as "doesn't know this phone"; a dead address doesn't. */
    @Test fun aDeadAddressIsNotALockedTv() {
        FakeTv("127.0.0.30", 0, "LOCKED", knowsPhone = false).use { tv ->
            assertEquals(Scanner.Probe.NotAllowed, Scanner.probe(tv.host, tv.port, key.private))
            assertEquals(Scanner.Probe.NoAnswer, Scanner.probe("127.0.0.31", tv.port, key.private))
            assertEquals(listOf(2), tv.auth.toList())   // a signature only, never the key itself
        }
    }

    @Test fun searchKnowsASavedTvAtItsNewAddress() {
        FakeTv("127.0.0.77", 0, "MINE").use { tv ->
            val d = saved("127.0.0.20", tv.port, "MINE")
            assertEquals(d, Scanner.look(tv.host, tv.port, key, Saved(listOf(d), d.id))?.moved)
            // It still answers at the saved address too (Wi-Fi and Ethernet): it hasn't moved.
            FakeTv("127.0.0.20", tv.port, "MINE").use {
                val f = Scanner.look(tv.host, tv.port, key, Saved(listOf(d), d.id))!!
                assertEquals(null, f.moved)
                assertTrue(Saved(listOf(d), d.id).knows(f.host, f.port, f.ident!!.serial))
            }
            // Someone else answers at the saved address: that isn't the TV.
            FakeTv("127.0.0.20", tv.port, "OTHER").use {
                assertEquals(d, Scanner.look(tv.host, tv.port, key, Saved(listOf(d), d.id))?.moved)
            }
        }
    }
}
