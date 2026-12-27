// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.BatteryUnknown
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Battery0Bar
import androidx.compose.material.icons.rounded.Battery2Bar
import androidx.compose.material.icons.rounded.Battery3Bar
import androidx.compose.material.icons.rounded.Battery4Bar
import androidx.compose.material.icons.rounded.Battery5Bar
import androidx.compose.material.icons.rounded.Battery6Bar
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LaptopWindows
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import kotlin.math.roundToInt

/*
 * Laptop screen ("⋯" › Laptop), hidden Admin screen, the power button's "Ask each time" sheet and the snackbar.
 * Same look as the rest of the app: C colors, 20 dp side margins, 12–16 dp rounded surfaces, orange accent.
 */

// ------------------------------------------------------------------ laptop screen

@Composable
fun LaptopScreen(onBack: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    var info by remember { mutableStateOf(PcCache.info) }
    var status by remember { mutableStateOf(PcCache.status) }
    var refreshing by remember { mutableStateOf(false) }
    var poke by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf<String?>(null) }
    var customTimer by remember { mutableStateOf(false) }
    var timeFor by remember { mutableStateOf<String?>(null) }   // "bedtime" or "awake"
    var report by remember { mutableStateOf(false) }
    var touchpad by remember { mutableStateOf(false) }

    var misses by remember { mutableIntStateOf(0) }

    suspend fun refresh() {
        if (!PcLink.hasToken) return
        refreshing = true
        val (r, i) = PcLink.info()
        // One missed poll keeps the last answer on screen; two in a row (~10 s) show the offline card.
        misses = if (r.ok) 0 else misses + 1
        if (r.ok || misses >= 2 || status?.ok != true) status = r
        if (i != null) info = i
        PcCache.status = r
        PcCache.info = info
        refreshing = false
    }

    // /info only while this screen is visible: every 5 s, and right after each action.
    LaunchedEffect(poke) {
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                refresh()
                delay(5_000)
            }
        }
    }

    fun act(label: String, command: String) {
        running = command
        PcLink.run(ctx, label, command) {
            running = null
            poke++
        }
    }

    val st = status
    val online = st?.ok == true && info != null
    val i = info.takeIf { online }
    val usable = online && i?.limited == false

    if (touchpad) {
        LaptopTouchpadScreen(onBack = { touchpad = false; poke++ })
        return
    }

    Column(Modifier.fillMaxSize()) {
        PcTopBar(stringResource(R.string.pc_title), onBack, refreshing) { scope.launch { refresh() } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
            when {
                !PcLink.hasToken -> EmptyCard(
                    Icons.Rounded.LaptopWindows, stringResource(R.string.pc_empty_setup_title), stringResource(R.string.pc_empty_setup_body),
                    stringResource(R.string.pc_open_settings), onSettings,
                )
                st == null -> LoadingCard()
                !online -> OfflineCard(st, onRetry = { scope.launch { refresh() } }, onSettings = onSettings)
                else -> StatusCard(i!!, onBack = { act(ctx.getString(R.string.pc_back), "back") }, running == "back")
            }

            // Actions only when the laptop can take them; the card above says what to do otherwise.
            if (usable) Column {
                Spacer(Modifier.height(12.dp))
                BigButton(
                    Icons.Rounded.Lock, stringResource(R.string.pc_lock_now), Tone.Accent, usable, running == "lock",
                    Modifier.padding(horizontal = 16.dp),
                ) { act(ctx.getString(R.string.pc_lock), "lock") }
                // Hidden only when the laptop says it's turned off; an older Watchdog gets an "update it" message instead.
                if (i?.touchpad != false && i?.locked != true) {
                    Spacer(Modifier.height(8.dp))
                    BigButton(
                        Icons.Rounded.Mouse, stringResource(R.string.pc_touchpad), Tone.Normal, usable, false,
                        Modifier.padding(horizontal = 16.dp), height = 56.dp, sub = stringResource(R.string.pc_touchpad_sub),
                    ) { touchpad = true }
                }

                PcSection(stringResource(R.string.pc_sec_timer))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in listOf(15, 30, 60)) {
                        Pill(stringResource(R.string.idle_min, m), false, usable, Modifier.weight(1f)) {
                            act(ctx.getString(R.string.pc_timer_set, m), "sleep in $m")
                        }
                    }
                    Pill(stringResource(R.string.pc_custom), false, usable, Modifier.weight(1f)) { customTimer = true }
                }
                i?.sleepAt?.let { at ->
                    NoteRow(Icons.Rounded.Timer, stringResource(R.string.pc_sleeps_at, at), stringResource(R.string.cancel), usable) {
                        act(ctx.getString(R.string.pc_cancel_timer), "cancel")
                    }
                }
                Text(
                    stringResource(R.string.pc_timer_hint), color = C.SubText, fontSize = 12.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp),
                )

                PcSection(stringResource(R.string.pc_sec_schedule))
                ValueRow(
                    Icons.Rounded.Bedtime, stringResource(R.string.pc_bedtime),
                    i?.bedtime?.let { stringResource(R.string.pc_bedtime_on, it) } ?: stringResource(R.string.pc_off),
                    usable, onClear = if (i?.bedtime != null) { { act(ctx.getString(R.string.pc_bedtime), "bedtime off") } } else null,
                ) { timeFor = "bedtime" }
                ValueRow(
                    Icons.Rounded.Coffee, stringResource(R.string.pc_awake),
                    i?.awakeUntil?.let { stringResource(R.string.pc_until, it) } ?: stringResource(R.string.pc_off),
                    usable, onClear = if (i?.awakeUntil != null) { { act(ctx.getString(R.string.pc_awake), "awake off") } } else null,
                ) { timeFor = "awake" }
                ToggleRow(
                    Icons.Rounded.School, stringResource(R.string.pc_study), stringResource(R.string.pc_study_sub),
                    i?.study == true, usable, running?.startsWith("study") == true,
                ) { on -> act(ctx.getString(R.string.pc_study), if (on) "study" else "study off") }

                PcSection(stringResource(R.string.pc_sec_media))
                MediaRow(usable) { cmd, label -> act(label, cmd) }
                VolumeRow(usable) { cmd, label -> act(label, cmd) }

                PcSection(stringResource(R.string.pc_sec_clip))
                ClipField(usable) { text -> act(ctx.getString(R.string.pc_clip_sent_label), "clip $text") }

                PcSection(stringResource(R.string.pc_sec_more))
                ValueRow(Icons.Rounded.Summarize, stringResource(R.string.pc_report), stringResource(R.string.pc_report_sub), usable) { report = true }
            }
        }
    }

    if (customTimer) {
        MinutesDialog(onDismiss = { customTimer = false }) { m ->
            customTimer = false
            act(ctx.getString(R.string.pc_timer_set, m), "sleep in $m")
        }
    }
    timeFor?.let { what ->
        val current = if (what == "bedtime") info?.bedtime else info?.awakeUntil
        TimeDialog(
            title = stringResource(if (what == "bedtime") R.string.pc_bedtime else R.string.pc_awake),
            initial = current,
            onDismiss = { timeFor = null },
        ) { h, m ->
            timeFor = null
            val hm = PcInput.hhmm(h, m)
            if (what == "bedtime") act(ctx.getString(R.string.pc_bedtime), "bedtime $hm")
            else act(ctx.getString(R.string.pc_awake), "awake until $hm")
        }
    }
    if (report) TextSheet(stringResource(R.string.pc_report), { PcLink.send("report") }) { report = false }
}

/** Last /info, so the screen opens with something while the first refresh runs. */
object PcCache {
    var info: PcInfo? = null
    var status: PcResult? = null
}

@Composable
private fun StatusCard(i: PcInfo, onBack: () -> Unit, backRunning: Boolean) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                i.away -> StateChip(C.Green, Icons.Rounded.Lock, stringResource(R.string.pc_state_away))
                i.pausedUntil != null -> StateChip(C.Amber, Icons.Rounded.PhonelinkLock, stringResource(R.string.pc_state_paused, i.pausedUntil))
                i.locked -> StateChip(C.Green, Icons.Rounded.Lock, stringResource(R.string.pc_state_locked))
                else -> StateChip(C.Amber, Icons.Rounded.LockOpen, stringResource(R.string.pc_state_unlocked))
            }
            Spacer(Modifier.weight(1f))
            if (!i.limited) Battery(i)
        }
        if (i.limited) {
            Text(
                stringResource(if (i.away) R.string.pc_away_note else R.string.pc_paused_note),
                color = C.SubText, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp),
            )
            if (i.away) {
                Spacer(Modifier.height(12.dp))
                BigButton(Icons.Rounded.LockOpen, stringResource(R.string.pc_back), Tone.Accent, true, backRunning, height = 52.dp, onClick = onBack)
            }
            return@Card
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) {
            Fact(
                stringResource(R.string.pc_activity),
                if (i.inUse) stringResource(R.string.pc_in_use_now) else stringResource(R.string.pc_idle, span(i.lastInputS ?: 0)),
                if (i.inUse) C.Accent else C.Text, Modifier.weight(1f),
            )
            Fact(stringResource(R.string.pc_uptime), i.uptimeS?.let { span(it) } ?: "–", C.Text, Modifier.weight(1f))
            Fact(stringResource(R.string.pc_hotspot), stringResource(R.string.pc_devices_n, i.devices.size), C.Text, Modifier.weight(1f))
        }
        if (i.devices.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(C.FieldEdge))
            Spacer(Modifier.height(6.dp))
            for (d in i.devices) DeviceRow(d)
        }
        if (i.unknownDevices.isNotEmpty() || i.newDevices.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.Amber.copy(alpha = 0.14f)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Warning, null, tint = C.Amber, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.pc_unknown_device), color = C.Text, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun Battery(i: PcInfo) {
    val p = i.batteryPercent
    val icon = when {
        p == null -> Icons.Rounded.Power
        i.charging || (i.onCharger && p >= 99) -> if (i.charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryFull
        p >= 95 -> Icons.Rounded.BatteryFull
        p >= 80 -> Icons.Rounded.Battery6Bar
        p >= 65 -> Icons.Rounded.Battery5Bar
        p >= 50 -> Icons.Rounded.Battery4Bar
        p >= 35 -> Icons.Rounded.Battery3Bar
        p >= 20 -> Icons.Rounded.Battery2Bar
        else -> Icons.Rounded.Battery0Bar
    }
    val tint = if (p != null && p < 20 && !i.onCharger) C.Red else C.Text
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(4.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(if (p == null) stringResource(R.string.pc_mains) else percent(p), color = tint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(if (i.charging) R.string.pc_charging else if (i.onCharger) R.string.pc_plugged else R.string.pc_on_battery),
                color = C.SubText, fontSize = 11.sp,
            )
        }
    }
}

/** 64 % / 64 % / ٦٤٪: the phone's own way of writing a percentage. */
private fun percent(p: Int): String = NumberFormat.getPercentInstance().format(p / 100.0)

@Composable
private fun DeviceRow(d: PcInfo.Device) {
    val n = d.name.lowercase()
    val icon = when {
        "tv" in n || "fire" in n -> Icons.Rounded.Tv
        "phone" in n || "s26" in n || "galaxy" in n || "iphone" in n || "pixel" in n -> Icons.Rounded.PhoneAndroid
        else -> Icons.Rounded.DevicesOther
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (d.known) C.SubText else C.Amber, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(d.name, color = C.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (!d.known) {
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.pc_new), color = C.AccentText, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(C.Amber).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
        // Last part of the IP, always left-to-right (".206", also in Arabic).
        d.ip?.let {
            Text(
                "." + it.substringAfterLast('.'), color = C.SubText, fontSize = 12.sp,
                style = TextStyle(textDirection = TextDirection.Ltr), modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun Fact(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = C.SubText, fontSize = 11.sp, maxLines = 1)
        Text(value, color = color, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "3 d 4 h", "2 h 05 min", "12 min", "40 s". */
@Composable
private fun span(seconds: Long): String {
    val d = seconds / 86_400
    val h = seconds % 86_400 / 3_600
    val m = seconds % 3_600 / 60
    return when {
        d > 0 -> stringResource(R.string.pc_span_dh, d.toInt(), h.toInt())
        h > 0 -> stringResource(R.string.pc_span_hm, h.toInt(), m.toInt())
        m > 0 -> stringResource(R.string.pc_span_m, m.toInt())
        else -> stringResource(R.string.pc_span_s, seconds.toInt())
    }
}

@Composable
private fun OfflineCard(r: PcResult, onRetry: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val (title, body) = when (r.kind) {
        PcKind.NotOnHotspot -> stringResource(R.string.pc_off_hotspot_title) to stringResource(R.string.pc_off_hotspot_body)
        PcKind.LockedOut -> stringResource(R.string.pc_off_lockout_title) to stringResource(R.string.pc_e_lockout)
        PcKind.BadToken, PcKind.NotConfigured -> stringResource(R.string.pc_off_token_title) to stringResource(R.string.pc_e_token)
        PcKind.Clock -> stringResource(R.string.pc_off_clock_title) to stringResource(R.string.pc_e_clock)
        PcKind.Unreachable -> stringResource(R.string.pc_off_asleep_title) to stringResource(R.string.pc_off_asleep_body)
        else -> stringResource(R.string.pc_off_error_title) to PcLink.describe(ctx, r)
    }
    Card {
        StateChip(C.Gray, Icons.Rounded.Bedtime, stringResource(R.string.pc_state_offline))
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(C.Bg), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.WifiOff, null, tint = C.SubText, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(body, color = C.SubText, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(stringResource(R.string.menu_retry), true, true, Modifier.weight(1f), onClick = onRetry)
            if (r.kind == PcKind.BadToken || r.kind == PcKind.LockedOut) {
                Pill(stringResource(R.string.pc_open_settings), false, true, Modifier.weight(1f), onClick = onSettings)
            }
        }
    }
}

@Composable
private fun LoadingCard() {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = C.Accent)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.pc_checking), color = C.SubText, fontSize = 14.sp)
        }
    }
}

@Composable
private fun EmptyCard(icon: ImageVector, title: String, body: String, button: String, onClick: () -> Unit) {
    Card {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(C.Accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = C.Accent, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(title, color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(body, color = C.SubText, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            Pill(button, true, true, Modifier.fillMaxWidth(0.7f), onClick = onClick)
        }
    }
}

@Composable
private fun MediaRow(enabled: Boolean, send: (String, String) -> Unit) {
    val ctx = LocalContext.current
    // Media keys keep their left-to-right order in every language, like the remote.
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            RoundAction(Icons.Rounded.SkipPrevious, stringResource(R.string.pc_prev), enabled) { send("media prev", ctx.getString(R.string.pc_prev)) }
            RoundAction(Icons.Rounded.Pause, stringResource(R.string.pc_pause), enabled, big = true) { send("media pause", ctx.getString(R.string.pc_pause)) }
            RoundAction(Icons.Rounded.PlayArrow, stringResource(R.string.pc_play), enabled, big = true) { send("media play", ctx.getString(R.string.pc_play)) }
            RoundAction(Icons.Rounded.SkipNext, stringResource(R.string.pc_next), enabled) { send("media next", ctx.getString(R.string.pc_next)) }
        }
    }
}

@Composable
private fun VolumeRow(enabled: Boolean, send: (String, String) -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    var v by remember(PcLink.volume) { mutableStateOf(PcLink.volume.toFloat()) }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            enabled = enabled,
            onClick = {
                buzz(view)
                val mute = !PcLink.muted
                PcLink.muted = mute
                send(if (mute) "mute" else "unmute", ctx.getString(if (mute) R.string.pc_mute else R.string.pc_unmute))
            },
            modifier = Modifier.size(56.dp),
        ) {
            Icon(
                if (PcLink.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                stringResource(if (PcLink.muted) R.string.pc_unmute else R.string.pc_mute),
                tint = if (PcLink.muted) C.Accent else C.Icon,
            )
        }
        Slider(
            value = v, onValueChange = { v = it }, valueRange = 0f..100f, enabled = enabled,
            onValueChangeFinished = {
                val n = (v / 5).roundToInt() * 5
                PcLink.setVolume(ctx, n)
                PcLink.muted = false
                buzz(view)
                send("vol $n", ctx.getString(R.string.pc_volume_n, n))
            },
            colors = sliderColors(), modifier = Modifier.weight(1f),
        )
        Text("${v.roundToInt()}", color = C.SubText, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.width(34.dp))
    }
}

@Composable
private fun ClipField(enabled: Boolean, onSend: (String) -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    var text by remember { mutableStateOf("") }
    val shape = RoundedCornerShape(24.dp)
    val fits = PcInput.clipFits(text)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = text, onValueChange = { text = it }, enabled = enabled, maxLines = 4,
            textStyle = TextStyle(color = C.Text, fontSize = 15.sp),
            cursorBrush = SolidColor(C.Accent),
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(C.Field).border(1.dp, C.FieldEdge, shape)
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                        if (text.isEmpty()) Text(stringResource(R.string.pc_clip_hint), color = C.SubText, fontSize = 15.sp, maxLines = 1)
                        inner()
                    }
                    IconButton(enabled = enabled, onClick = {
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { text = it }
                    }) { Icon(Icons.Rounded.ContentPaste, stringResource(R.string.pc_paste), tint = C.SubText, modifier = Modifier.size(20.dp)) }
                }
            },
        )
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(if (enabled && fits) C.Accent else C.Surface)
                .clickable(enabled = enabled && fits) {
                    buzz(view)
                    onSend(text)
                    text = ""
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.pc_clip_send), tint = if (enabled && fits) C.AccentText else C.SubText)
        }
    }
    if (text.isNotBlank() && !fits) {
        Text(stringResource(R.string.pc_e_too_long), color = C.Red, fontSize = 12.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
    }
}

// ------------------------------------------------------------------ admin screen

@Composable
fun AdminScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var check by remember { mutableStateOf<PcResult?>(null) }
    var paused by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }   // "hibernate" | "panic"
    var logs by remember { mutableStateOf(false) }
    var resetKey by remember { mutableStateOf(false) }
    var enterKey by remember { mutableStateOf(false) }
    var poke by remember { mutableIntStateOf(0) }

    LaunchedEffect(PcLink.hasAdminKey, poke) {
        if (!PcLink.hasAdminKey) return@LaunchedEffect
        check = PcLink.send("ping", admin = true)
        paused = PcLink.info().second?.pausedUntil
    }

    fun admin(label: String, command: String) = PcLink.run(ctx, label, command, admin = true) { poke++ }

    Column(Modifier.fillMaxSize()) {
        PcTopBar(stringResource(R.string.admin_title), onBack, busy = false, onRefresh = null, icon = Icons.Rounded.Shield)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
            if (!PcLink.hasAdminKey) {
                EmptyCard(
                    Icons.Rounded.Key, stringResource(R.string.admin_no_key_title), stringResource(R.string.admin_no_key_body),
                    stringResource(R.string.admin_enter_key),
                ) { enterKey = true }
                return@Column
            }
            Card {
                val c = check
                val (dot, text) = when {
                    c == null -> C.Gray to stringResource(R.string.pc_checking)
                    c.ok -> C.Green to stringResource(R.string.admin_key_ok)
                    else -> C.Red to PcLink.describe(ctx, c)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(dot, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text(text, color = C.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
                Text(stringResource(R.string.admin_note), color = C.SubText, fontSize = 12.sp, modifier = Modifier.padding(start = 19.dp, top = 2.dp))
            }

            PcSection(stringResource(R.string.admin_sec_now))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(Icons.Rounded.Lock, stringResource(R.string.pc_lock), Tone.Accent, Modifier.weight(1f)) { admin(ctx.getString(R.string.pc_lock), "lock") }
                Tile(Icons.Rounded.ScreenLockPortrait, stringResource(R.string.admin_lock_off), Tone.Normal, Modifier.weight(1f)) {
                    PcLink.run(ctx, ctx.getString(R.string.admin_lock_off), "away", force = true) { poke++ }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(Icons.Rounded.Bedtime, stringResource(R.string.pc_sleep), Tone.Normal, Modifier.weight(1f)) { admin(ctx.getString(R.string.pc_sleep), "sleep") }
                Tile(Icons.Rounded.AcUnit, stringResource(R.string.pc_hibernate), Tone.Normal, Modifier.weight(1f)) { confirm = "hibernate" }
            }
            Spacer(Modifier.height(10.dp))
            BigButton(
                Icons.Rounded.Security, stringResource(R.string.admin_panic), Tone.Danger, true, false,
                Modifier.padding(horizontal = 16.dp), sub = stringResource(R.string.admin_panic_sub),
            ) { confirm = "panic" }

            PcSection(stringResource(R.string.admin_sec_power))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HoldTile(Icons.Rounded.RestartAlt, stringResource(R.string.admin_restart), Modifier.weight(1f)) { admin(ctx.getString(R.string.admin_restart), "restart") }
                HoldTile(Icons.Rounded.PowerSettingsNew, stringResource(R.string.admin_shutdown), Modifier.weight(1f)) { admin(ctx.getString(R.string.admin_shutdown), "shutdown") }
            }
            Text(
                stringResource(R.string.admin_hold_hint), color = C.SubText, fontSize = 12.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp),
            )

            PcSection(stringResource(R.string.admin_sec_more))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(Icons.AutoMirrored.Rounded.VolumeOff, stringResource(R.string.pc_mute), Tone.Normal, Modifier.weight(1f)) {
                    admin(ctx.getString(R.string.pc_mute), "mute")
                }
                if (paused == null) {
                    Tile(Icons.Rounded.PhonelinkLock, stringResource(R.string.admin_pause), Tone.Normal, Modifier.weight(1f)) {
                        admin(ctx.getString(R.string.admin_pause), "pause")
                    }
                } else {
                    Tile(Icons.Rounded.PhoneAndroid, stringResource(R.string.admin_unpause, paused!!), Tone.Normal, Modifier.weight(1f)) {
                        admin(ctx.getString(R.string.admin_unpause_label), "unpause")
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            ValueRow(Icons.Rounded.Cancel, stringResource(R.string.admin_cancel), stringResource(R.string.admin_cancel_sub), true) {
                admin(ctx.getString(R.string.admin_cancel), "cancel")
            }
            ValueRow(Icons.AutoMirrored.Rounded.ReceiptLong, stringResource(R.string.admin_log), stringResource(R.string.admin_log_sub), true) { logs = true }
            ValueRow(Icons.Rounded.Key, stringResource(R.string.admin_reset), stringResource(R.string.admin_reset_sub), true) { resetKey = true }
        }
    }

    when (confirm) {
        "hibernate" -> ConfirmDialog(
            stringResource(R.string.admin_hibernate_q), stringResource(R.string.admin_hibernate_body), stringResource(R.string.pc_hibernate), danger = false,
            onDismiss = { confirm = null },
        ) { confirm = null; admin(ctx.getString(R.string.pc_hibernate), "hibernate") }
        "panic" -> ConfirmDialog(
            stringResource(R.string.admin_panic_q), stringResource(R.string.admin_panic_sub), stringResource(R.string.admin_panic), danger = true,
            onDismiss = { confirm = null },
        ) { confirm = null; admin(ctx.getString(R.string.admin_panic), "panic") }
    }
    if (logs) {
        TextSheet(stringResource(R.string.admin_log), {
            val r = PcLink.send("report")
            if (r.ok) r.copy(text = r.text.substringAfter("last 20 log lines:", r.text).lines().joinToString("\n") { it.trim() }.trim()) else r
        }) { logs = false }
    }
    if (resetKey) {
        ConfirmDialog(
            stringResource(R.string.admin_reset_q), stringResource(R.string.admin_reset_body), stringResource(R.string.admin_reset_forget), danger = true,
            onDismiss = { resetKey = false },
        ) {
            resetKey = false
            PcLink.setAdminKey(ctx, "")
            PcFeedback.show(true, ctx.getString(R.string.admin_reset_done))
        }
    }
    if (enterKey) {
        SecretDialog(stringResource(R.string.admin_enter_key), stringResource(R.string.admin_key_label), onDismiss = { enterKey = false }) {
            enterKey = false
            val p = PcPairing.parse(it)
            if (p != null) PcLink.pair(ctx, p) else PcLink.setAdminKey(ctx, it)
            scope.launch { poke++ }
        }
    }
}

// ------------------------------------------------------------------ power button: ask each time

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerAskSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.Menu,
    ) { PowerAskContent(onDismiss) }
}

@Composable
fun PowerAskContent(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(
            stringResource(R.string.pm_title), color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        for (m in PowerMode.entries.filter { it != PowerMode.ASK }) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable {
                    buzz(view)
                    onDismiss()
                    PowerButton.run(ctx, m)
                }.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(C.Surface), contentAlignment = Alignment.Center) {
                    Icon(powerIcon(m), null, tint = C.Icon, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(powerLabel(m)), color = C.Text, fontSize = 15.sp)
                    if (m.laptop == "auto") Text(stringResource(R.string.pm_auto_sub), color = C.SubText, fontSize = 12.sp)
                }
            }
        }
    }
}

fun powerLabel(m: PowerMode) = when (m) {
    PowerMode.TV -> R.string.pm_tv
    PowerMode.LAPTOP_SLEEP -> R.string.pm_pc_sleep
    PowerMode.LAPTOP_HIBERNATE -> R.string.pm_pc_hibernate
    PowerMode.LAPTOP_AUTO -> R.string.pm_pc_auto
    PowerMode.BOTH_SLEEP -> R.string.pm_both_sleep
    PowerMode.BOTH_HIBERNATE -> R.string.pm_both_hibernate
    PowerMode.BOTH_AUTO -> R.string.pm_both_auto
    PowerMode.ASK -> R.string.pm_ask
}

fun powerIcon(m: PowerMode): ImageVector = when (m) {
    PowerMode.TV -> Icons.Rounded.Tv
    PowerMode.LAPTOP_SLEEP, PowerMode.BOTH_SLEEP -> Icons.Rounded.Bedtime
    PowerMode.LAPTOP_HIBERNATE, PowerMode.BOTH_HIBERNATE -> Icons.Rounded.AcUnit
    PowerMode.LAPTOP_AUTO, PowerMode.BOTH_AUTO -> Icons.Rounded.Power
    PowerMode.ASK -> Icons.Rounded.PowerSettingsNew
}

// ------------------------------------------------------------------ snackbar + dialogs shown over every screen

/** One snackbar for laptop actions: progress, then the result with the laptop's reply; haptics on the result. */
@Composable
fun PcSnackbar(bottom: Dp) {
    val view = LocalView.current
    val msg = PcFeedback.current
    LaunchedEffect(msg?.id, msg?.state) {
        val m = msg ?: return@LaunchedEffect
        when (m.state) {
            PcFeedback.State.Working -> return@LaunchedEffect
            PcFeedback.State.Ok -> haptic(view, true)
            else -> haptic(view, false)
        }
        delay(if (m.state == PcFeedback.State.Busy) 8_000 else 4_500)
        PcFeedback.dismiss(m.id)
    }
    Box(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = bottom), contentAlignment = Alignment.BottomCenter) {
        var last by remember { mutableStateOf(msg) }
        if (msg != null) last = msg
        AnimatedVisibility(
            visible = msg != null,
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut(),
        ) {
            val m = last ?: return@AnimatedVisibility
            val bg = if (C.dark) Color(0xFF2E3138) else Color(0xFF2A2E35)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).background(bg)
                    .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (m.state) {
                    PcFeedback.State.Working -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = C.Accent)
                    PcFeedback.State.Ok -> Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF3DDC84), modifier = Modifier.size(22.dp))
                    PcFeedback.State.Busy -> Icon(Icons.Rounded.HourglassBottom, null, tint = Color(0xFFF5A524), modifier = Modifier.size(22.dp))
                    PcFeedback.State.Error -> Icon(Icons.Rounded.Error, null, tint = Color(0xFFF4525B), modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(vertical = 2.dp)) {
                    Text(
                        if (m.state == PcFeedback.State.Working) m.text + "…" else m.text,
                        color = Color(0xFFF1F2F4), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    if (m.detail.isNotEmpty()) {
                        Text(m.detail, color = Color(0xFFA9AEB6), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (m.action != null) {
                    TextButton(onClick = { PcFeedback.dismiss(m.id); m.action.invoke() }) {
                        Text(stringResource(R.string.pc_force), color = C.Accent, fontWeight = FontWeight.SemiBold)
                    }
                } else if (m.state != PcFeedback.State.Working) {
                    IconButton(onClick = { PcFeedback.dismiss(m.id) }) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.clear), tint = Color(0xFFA9AEB6), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

private fun haptic(view: View, ok: Boolean) {
    if (!UiPrefs.haptics) return
    val type = if (Build.VERSION.SDK_INT >= 30) {
        if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT
    } else {
        if (ok) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.LONG_PRESS
    }
    view.performHapticFeedback(type)
}

/** "Laptop in use" › Force: asks once more, then sends the same command with ?force=1. */
@Composable
fun ForceDialog() {
    val ctx = LocalContext.current
    val ask = PcFeedback.askForce ?: return
    ConfirmDialog(
        stringResource(R.string.pc_force_q, ask.label), stringResource(R.string.pc_force_body), stringResource(R.string.pc_force), danger = false,
        onDismiss = { PcFeedback.askForce = null },
    ) {
        PcFeedback.askForce = null
        PcLink.run(ctx, ask.label, ask.command, admin = ask.admin, force = true)
    }
}

/** A pairing link opened from outside the app: shows where it points before anything is saved. */
@Composable
fun PairingDialog() {
    val ctx = LocalContext.current
    val p = PcLink.pendingPairing ?: return
    ConfirmDialog(
        stringResource(R.string.pair_q),
        stringResource(R.string.pair_body, p.host + ":" + p.port) + if (p.adminKey.isNotEmpty()) "\n" + stringResource(R.string.pair_with_admin) else "",
        stringResource(R.string.pair_ok), danger = false,
        onDismiss = { PcLink.pendingPairing = null },
    ) {
        PcLink.pendingPairing = null
        PcLink.pair(ctx, p)
        PcFeedback.show(true, ctx.getString(R.string.pair_done, p.host))
    }
}

// ------------------------------------------------------------------ building blocks

enum class Tone { Normal, Accent, Danger }

@Composable
fun PcTopBar(title: String, onBack: () -> Unit, busy: Boolean, icon: ImageVector? = null, onRefresh: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = C.Icon) }
        if (icon != null) {
            Icon(icon, null, tint = C.Accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(title, color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = C.Accent)
        if (onRefresh != null) {
            IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh), tint = C.SubText) }
        }
    }
}

@Composable
private fun Card(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(16.dp),
        content = content,
    )
}

@Composable
private fun PcSection(title: String) {
    Text(
        title, color = C.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp),
    )
}

@Composable
private fun StateChip(color: Color, icon: ImageVector, text: String) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun BigButton(
    icon: ImageVector, label: String, tone: Tone, enabled: Boolean, busy: Boolean, modifier: Modifier = Modifier,
    height: Dp = 64.dp, sub: String? = null, onClick: () -> Unit,
) {
    val view = LocalView.current
    val (bg, fg) = toneColors(tone)
    Row(
        modifier.fillMaxWidth().heightIn(min = height).clip(RoundedCornerShape(18.dp)).background(bg)
            .clickable(enabled = enabled && !busy) { buzz(view); onClick() }.padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = fg)
        else Icon(icon, null, tint = fg, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label, color = fg, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (sub != null) Text(sub, color = fg.copy(alpha = 0.8f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun toneColors(tone: Tone): Pair<Color, Color> = when (tone) {
    Tone.Accent -> C.Accent to C.AccentText
    Tone.Danger -> C.Red to Color.White
    Tone.Normal -> C.Surface to C.Text
}

/** Square-ish action tile, at least 56 dp tall. */
@Composable
private fun Tile(icon: ImageVector, label: String, tone: Tone, modifier: Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    val (bg, fg) = toneColors(tone)
    Column(
        modifier.heightIn(min = 84.dp).clip(RoundedCornerShape(16.dp)).background(bg)
            .then(if (tone == Tone.Normal) Modifier.border(1.dp, C.FieldEdge, RoundedCornerShape(16.dp)) else Modifier)
            .clickable { buzz(view); onClick() }.padding(12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Restart / Shut down: hold for 1.5 s; a red fill shows the progress, letting go early cancels. */
@Composable
private fun HoldTile(icon: ImageVector, label: String, modifier: Modifier, onConfirmed: () -> Unit) {
    val view = LocalView.current
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(
        modifier.heightIn(min = 84.dp).clip(RoundedCornerShape(16.dp))
            .border(1.5.dp, C.Red, RoundedCornerShape(16.dp))
            .drawBehind {
                val w = size.width * progress.value
                drawRect(C.Red.copy(alpha = 0.85f), topLeft = androidx.compose.ui.geometry.Offset(if (rtl) size.width - w else 0f, 0f), size = Size(w, size.height))
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    buzz(view)
                    val job = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(1_500, easing = LinearEasing))
                        buzz(view, HapticFeedbackConstants.LONG_PRESS)
                        onConfirmed()
                    }
                    waitForUpOrCancellation()
                    if (progress.value < 1f) job.cancel()
                    scope.launch { progress.animateTo(0f, tween(200)) }
                }
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val fg = if (progress.value > 0.5f) Color.White else C.Red
        Icon(icon, null, tint = fg, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun RoundAction(icon: ImageVector, label: String, enabled: Boolean, big: Boolean = false, onClick: () -> Unit) {
    val view = LocalView.current
    val d = if (big) 64.dp else 56.dp
    Box(
        Modifier.size(d).clip(CircleShape).background(if (big) C.OkFill else C.Surface)
            .then(if (big) Modifier.border(1.dp, C.OkEdge, CircleShape) else Modifier)
            .clickable(enabled = enabled) { buzz(view); onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = C.Icon, modifier = Modifier.size(if (big) 30.dp else 26.dp)) }
}

@Composable
private fun Pill(label: String, primary: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(if (primary) C.Accent else C.Bg)
            .then(if (primary) Modifier else Modifier.border(1.dp, C.FieldEdge, RoundedCornerShape(12.dp)))
            .clickable(enabled = enabled) { buzz(view); onClick() }.padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (primary) C.AccentText else C.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NoteRow(icon: ImageVector, text: String, action: String, enabled: Boolean, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(C.Accent.copy(alpha = 0.14f))
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = C.Accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        TextButton(onClick = onAction, enabled = enabled) { Text(action, color = C.Accent, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun ValueRow(icon: ImageVector, title: String, value: String, enabled: Boolean, onClear: (() -> Unit)? = null, onClick: () -> Unit) {
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled) { buzz(view); onClick() }.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = C.SubText, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = 15.sp)
            Text(value, color = C.SubText, fontSize = 13.sp)
        }
        if (onClear != null) {
            IconButton(onClick = onClear, enabled = enabled) { Icon(Icons.Rounded.Close, stringResource(R.string.pc_turn_off), tint = C.SubText) }
        }
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, sub: String, checked: Boolean, enabled: Boolean, busy: Boolean, onChange: (Boolean) -> Unit) {
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled && !busy) { buzz(view); onChange(!checked) }
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = C.SubText, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = C.Text, fontSize = 15.sp)
            Text(sub, color = C.SubText, fontSize = 12.sp)
        }
        Spacer(Modifier.width(12.dp))
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = C.Accent)
        else Switch(
            checked = checked, onCheckedChange = { buzz(view); onChange(it) }, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = C.AccentText, checkedTrackColor = C.Accent,
                uncheckedThumbColor = C.SubText, uncheckedTrackColor = C.Surface, uncheckedBorderColor = C.FieldEdge,
            ),
        )
    }
}

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, danger: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirm, color = if (danger) C.Red else C.Accent, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun MinutesDialog(onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var text by remember { mutableStateOf("45") }
    val m = PcInput.minutes(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text(stringResource(R.string.pc_custom_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { t -> text = t.filter { it.isDigit() }.take(3) }, singleLine = true, isError = m == null,
                    label = { Text(stringResource(R.string.pc_minutes)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.pc_minutes_help), color = if (m == null) C.Red else C.SubText, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { m?.let(onPick) }, enabled = m != null) { Text(stringResource(R.string.pc_start)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(title: String, initial: String?, onDismiss: () -> Unit, onPick: (Int, Int) -> Unit) {
    val ctx = LocalContext.current
    val h0 = initial?.substringBefore(':')?.toIntOrNull() ?: 23
    val m0 = initial?.substringAfter(':')?.toIntOrNull() ?: 30
    val state = rememberTimePickerState(h0, m0, DateFormat.is24HourFormat(ctx))
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text(title) },
        text = {
            TimePicker(
                state,
                colors = TimePickerDefaults.colors(
                    clockDialColor = C.Bg, selectorColor = C.Accent, containerColor = C.Surface,
                    periodSelectorSelectedContainerColor = C.Accent.copy(alpha = 0.25f),
                    timeSelectorSelectedContainerColor = C.Accent.copy(alpha = 0.25f),
                    timeSelectorUnselectedContainerColor = C.Bg,
                    timeSelectorSelectedContentColor = C.Text, timeSelectorUnselectedContentColor = C.Text,
                    clockDialSelectedContentColor = C.AccentText, clockDialUnselectedContentColor = C.Text,
                ),
            )
        },
        confirmButton = { TextButton(onClick = { onPick(state.hour, state.minute) }) { Text(stringResource(R.string.pc_set)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun SecretDialog(title: String, label: String, initial: String = "", onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Surface,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(value = text, onValueChange = { text = it.trim() }, singleLine = true, label = { Text(label) })
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.pc_paste_link_help), color = C.SubText, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }, enabled = text.isNotEmpty()) { Text(stringResource(R.string.rb_link_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Report / log: the laptop's text in a monospace sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextSheet(title: String, load: suspend () -> PcResult, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var result by remember { mutableStateOf<PcResult?>(null) }
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(n) {
        result = null
        result = load()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = C.Menu,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = C.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (result == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = C.Accent)
                IconButton(onClick = { n++ }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh), tint = C.SubText) }
            }
            val r = result
            when {
                r == null -> Text(stringResource(R.string.pc_checking), color = C.SubText, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp))
                !r.ok -> Text(PcLink.describe(ctx, r), color = C.Red, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp))
                else -> androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(
                        Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(C.Bg)
                            .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp),
                    ) {
                        Text(r.text, color = C.Text, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace, softWrap = false)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
