// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The laptop mouse stream while the touchpad screen is open (and the app is in front).
 * A dropped stream reconnects on the next touch; a refusal (locked, away, turned off) waits for Reconnect or a touch.
 */
object PcTouchpad {
    enum class Phase { Off, Connecting, Live, Ended }

    var phase by mutableStateOf(Phase.Off)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    @Volatile var stream: PcMouseStream? = null
        private set
    private var wanted = false
    /** 401 / 404: touching again won't help, only Settings or a Watchdog update will. */
    private var dead = false
    private var lastTry = 0L
    /** Bumped by every connect and stop, so a slow handshake from before can't come back as a second stream. */
    private var gen = 0

    fun start(c: Context) {
        wanted = true
        dead = false
        connect(c)
    }

    fun stop() {
        wanted = false
        gen++
        stream?.close()
        stream = null
        phase = Phase.Off
        message = null
    }

    /** A finger came down on the pad. */
    fun ensure(c: Context) {
        if (!wanted || dead || phase != Phase.Ended) return
        if (System.currentTimeMillis() - lastTry < 1_500) return
        connect(c)
    }

    fun retry(c: Context) {
        dead = false
        connect(c)
    }

    private fun connect(c: Context) {
        if (phase == Phase.Connecting || phase == Phase.Live) return
        val app = c.applicationContext
        val g = ++gen
        lastTry = System.currentTimeMillis()
        phase = Phase.Connecting
        message = null
        PcLink.scope.launch {
            val s = PcLink.mouseStream { ended, error, bye -> PcLink.scope.launch { onEnd(app, ended, error, bye) } }
            if (s == null) {
                if (g == gen) end(app.getString(R.string.pc_e_setup), dead = true)
                return@launch
            }
            val failure = withContext(Dispatchers.IO) { runCatching { s.open() }.exceptionOrNull() }
            when {
                g != gen || !wanted -> s.close()
                failure == null -> {
                    stream = s
                    phase = Phase.Live
                }
                failure is PcMouseRefused -> refused(app, failure)
                else -> end(PcLink.describe(app, PcLink.errorResult(failure)))
            }
        }
    }

    private fun refused(c: Context, r: PcMouseRefused) {
        val body = r.body.trim()
        when {
            r.code == 404 -> end(c.getString(R.string.pc_touch_update), dead = true)
            r.code == 401 -> end(PcLink.describe(c, PcResult.fromHttp(r.code, body, false)), dead = true)
            "locked" in body -> end(c.getString(R.string.pc_touch_locked))
            "turned off" in body -> end(c.getString(R.string.pc_touch_off))
            else -> end(PcLink.describe(c, PcResult.fromHttp(r.code, body, false)))
        }
    }

    private fun onEnd(c: Context, s: PcMouseStream, error: Throwable?, bye: PcMouseProto.Bye?) {
        if (stream !== s) return   // an older stream, or stopped on purpose
        stream = null
        if (!wanted) return
        end(
            when (bye) {
                PcMouseProto.Bye.Locked -> c.getString(R.string.pc_touch_locked)
                PcMouseProto.Bye.Away -> c.getString(R.string.pc_e_away)
                PcMouseProto.Bye.Paused -> c.getString(R.string.pc_touch_paused)
                PcMouseProto.Bye.Off -> c.getString(R.string.pc_touch_off)
                PcMouseProto.Bye.Replaced -> c.getString(R.string.pc_touch_replaced)
                null -> c.getString(R.string.pc_touch_dropped)
            },
        )
    }

    private fun end(text: String, dead: Boolean = false) {
        this.dead = dead
        phase = Phase.Ended
        message = text
    }
}

/** Gestures → laptop mouse: tap = left click, two-finger tap = right click, smooth two-finger scrolling. */
class LaptopPad(private val ctx: Context) : PadSink {
    private val math = PadMath { UiPrefs.touchpadSpeed }

    override fun begin() = PcTouchpad.ensure(ctx)

    override fun move(dx: Float, dy: Float) {
        val (x, y) = math.move(dx, dy)
        PcTouchpad.stream?.move(x, y)
    }

    override fun scroll(notchesX: Float, notchesY: Float) {
        val (h, v) = math.wheel(notchesX, notchesY)
        PcTouchpad.stream?.wheel(v, h)
    }

    override fun tap() {
        PcTouchpad.stream?.click(PcMouseProto.LEFT)
    }

    override fun twoFingerTap() {
        PcTouchpad.stream?.click(PcMouseProto.RIGHT)
    }
}

@Composable
fun LaptopTouchpadScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    BackHandler(onBack = onBack)
    // Only while this screen is visible and the app is in front.
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> PcTouchpad.start(ctx)
                Lifecycle.Event.ON_STOP -> PcTouchpad.stop()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) PcTouchpad.start(ctx)
        onDispose {
            lifecycle.removeObserver(obs)
            PcTouchpad.stop()
        }
    }
    val sink = remember { LaptopPad(ctx.applicationContext) }
    val phase = PcTouchpad.phase

    Column(Modifier.fillMaxSize()) {
        PcTopBar(stringResource(R.string.pc_touch_title), onBack, phase == PcTouchpad.Phase.Connecting, Icons.Rounded.Mouse, null)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (color, text) = when (phase) {
                PcTouchpad.Phase.Live -> C.Green to stringResource(R.string.pc_touch_live)
                PcTouchpad.Phase.Ended -> C.Red to (PcTouchpad.message ?: "")
                else -> C.SubText to stringResource(R.string.pc_touch_connecting)
            }
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(10.dp))
            Text(text, color = if (phase == PcTouchpad.Phase.Ended) C.Text else C.SubText, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (phase == PcTouchpad.Phase.Ended) {
                TextButton(onClick = { PcTouchpad.retry(ctx) }) { Text(stringResource(R.string.pc_touch_retry), color = C.Accent) }
            }
        }
        Touchpad(
            Modifier.weight(1f).fillMaxWidth().padding(bottom = 10.dp),
            sink = sink,
            help = stringResource(R.string.pc_touch_help),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PadButton(
                    stringResource(R.string.pc_touch_left), Modifier.weight(2f),
                    onDown = { PcTouchpad.stream?.button(PcMouseProto.LEFT, true) },
                    onUp = { PcTouchpad.stream?.button(PcMouseProto.LEFT, false) },
                )
                PadButton(
                    stringResource(R.string.pc_touch_right), Modifier.weight(1f),
                    onDown = { PcTouchpad.stream?.click(PcMouseProto.RIGHT) },
                    onUp = {},
                )
            }
        }
    }
}
