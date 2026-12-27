// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel

/**
 * When the connection loop may search the network for a device that isn't at its saved address: at once, then
 * again and again with growing pauses, so a TV that is still starting is found too. They stay short: it only
 * runs while someone looks at the app and waits for the TV. Times are in milliseconds.
 */
class FindPlan {
    private var searches = 0
    private var next: Long? = null

    fun due(now: Long) = waitMs(now) == 0L

    fun waitMs(now: Long): Long = next?.let { (it - now).coerceAtLeast(0) } ?: 0L

    /** A search has just ended. */
    fun searched(now: Long) {
        next = now + PAUSES[searches.coerceAtMost(PAUSES.lastIndex)]
        searches++
    }

    /** Connected, another network, or the app was opened again: the next search may start at once. */
    fun restart() {
        searches = 0
        next = null
    }

    private companion object {
        val PAUSES = longArrayOf(5_000, 10_000, 15_000, 20_000)
    }
}

/** An address and a port. */
typealias Spot = Pair<String, Int>

/** Tries [spots] for [timeoutMs], calls onOpen for each one that takes the connection, returns those that gave no answer. */
typealias Dial = (spots: List<Spot>, timeoutMs: Long, onOpen: (Spot) -> Unit) -> List<Spot>

/** Goes through the addresses of a network and looks at every device that answers. */
object Finder {
    /** A whole search never takes longer than this. */
    const val SEARCH_MS = 7_500L
    private const val QUICK_MS = 800L
    private const val SLOW_MS = 3_000L

    private val workers = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * [look] says what is at an open port (null: nothing of interest). [onFound] gets the answers one by one, as
     * they come, in the caller's context; the search ends early when it returns true.
     */
    suspend fun <T : Any> find(
        subnets: List<String>, ports: List<Int>, look: (Spot) -> T?, dial: Dial = ::dial, onFound: (T) -> Boolean,
    ) {
        val results = Channel<T>(Channel.UNLIMITED)
        // Not a child of the caller: a device that stops answering can hold its thread for some seconds, and the
        // search doesn't wait for that.
        val job = workers.launch {
            val gate = Semaphore(8)
            coroutineScope {
                openPorts(subnets, ports, dial) { spot ->
                    launch { gate.withPermit { runCatching { look(spot) }.getOrNull() }?.let { results.trySend(it) } }
                }
            }
        }
        job.invokeOnCompletion { results.close() }
        try {
            withTimeoutOrNull(SEARCH_MS) { for (r in results) if (onFound(r)) break }
        } finally {
            job.cancel()
        }
    }

    /**
     * Two rounds: a quick one over all addresses, then a slower one over those that gave no answer, for a Stick
     * that is just waking up. More networks share the same time.
     */
    suspend fun openPorts(subnets: List<String>, ports: List<Int>, dial: Dial, onOpen: (Spot) -> Unit) {
        if (subnets.isEmpty()) return
        val quick = minOf(QUICK_MS, 3 * QUICK_MS / subnets.size)
        val silent = subnets.map { sn ->
            val spots = (1..254).flatMap { i -> ports.map { p -> "$sn.$i" to p } }
            runInterruptible(Dispatchers.IO) { dial(spots, quick, onOpen) }
        }.filter { it.isNotEmpty() }
        for (spots in silent) runInterruptible(Dispatchers.IO) { dial(spots, SLOW_MS / silent.size, onOpen) }
    }

    /** Connects to all [spots] at the same time on this one thread. A refused connection is an answer too. */
    fun dial(spots: List<Spot>, timeoutMs: Long, onOpen: (Spot) -> Unit): List<Spot> {
        val silent = LinkedHashSet(spots)
        fun opened(s: Spot) {
            silent.remove(s)
            onOpen(s)
        }
        val end = System.nanoTime() + timeoutMs * 1_000_000
        var waiting = 0
        Selector.open().use { selector ->
            try {
                for (s in spots) {
                    val ch = try {
                        SocketChannel.open()
                    } catch (e: IOException) {
                        break   // no more sockets: the rest gets its turn in the next round
                    }
                    try {
                        ch.configureBlocking(false)
                        if (ch.connect(InetSocketAddress(s.first, s.second))) {
                            ch.close()
                            opened(s)
                        } else {
                            ch.register(selector, SelectionKey.OP_CONNECT, s)
                            waiting++
                        }
                    } catch (e: IOException) {
                        ch.close()
                    }
                }
                while (waiting > 0) {
                    if (Thread.interrupted()) throw InterruptedException()
                    val left = (end - System.nanoTime()) / 1_000_000
                    if (left <= 0) break
                    selector.select(left)
                    for (key in selector.selectedKeys()) {
                        @Suppress("UNCHECKED_CAST")
                        val s = key.attachment() as Spot
                        val ch = key.channel() as SocketChannel
                        val open = try {
                            ch.finishConnect()
                        } catch (e: IOException) {
                            if (e.message.orEmpty().contains("refused", ignoreCase = true)) silent.remove(s)
                            false
                        }
                        ch.close()   // also takes the key out of the selector
                        waiting--
                        if (open) opened(s)
                    }
                    selector.selectedKeys().clear()
                }
            } finally {
                selector.keys().forEach { runCatching { it.channel().close() } }
            }
        }
        return silent.toList()
    }
}
