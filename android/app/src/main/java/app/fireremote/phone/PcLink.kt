// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.service.quicksettings.TileService
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Laptop control through Hotspot Watchdog (Settings › Laptop, off by default).
 * Every request is signed (token for normal commands, admin key for /admin/...), sent once, and answered with a [PcResult].
 */
object PcLink {
    var enabled by mutableStateOf(false)
    var host by mutableStateOf("192.168.137.1")
    var port by mutableIntStateOf(8765)
    var powerMode by mutableStateOf(PowerMode.TV)
    var hasToken by mutableStateOf(false)
    var hasAdminKey by mutableStateOf(false)
    var volume by mutableIntStateOf(50)
    var muted by mutableStateOf(false)
    /** Last answer to /info or Test, for the Settings status line. */
    var lastStatus by mutableStateOf<PcResult?>(null)
    /** A pairing link opened from outside the app (camera app scan of the QR), waiting for the user's OK. */
    var pendingPairing by mutableStateOf<PcPairing?>(null)

    private lateinit var app: Context
    private var token: String = ""
    private var adminKey: String = ""
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** Stand-in laptop for the screenshot tests; null in the app. */
    var transport: (suspend (command: String, admin: Boolean, dry: Boolean, force: Boolean) -> PcResult)? = null

    /** Power-button laptop commands only while it's turned on and has a token. */
    val ready get() = enabled && hasToken

    private fun prefs(c: Context) = c.getSharedPreferences("fireremote", Context.MODE_PRIVATE)

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        val p = prefs(app)
        enabled = p.getBoolean("pc_enabled", false)
        host = p.getString("pc_host", null) ?: "192.168.137.1"
        port = p.getInt("pc_port", 8765)
        powerMode = PowerMode.of(p.getString("pc_power", null))
        volume = p.getInt("pc_volume", 50)
        token = Secret.read(app, "pc_token")
        adminKey = Secret.read(app, "pc_admin")
        hasToken = token.isNotEmpty()
        hasAdminKey = adminKey.isNotEmpty()
    }

    fun setEnabled(c: Context, on: Boolean) {
        enabled = on
        prefs(c).edit().putBoolean("pc_enabled", on).apply()
        lastStatus = null
        // The share-sheet entry and the Quick Settings tile only show up for people who use a laptop.
        c.packageManager.setComponentEnabledSetting(
            ComponentName(c, ShareToLaptopActivity::class.java),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        runCatching { TileService.requestListeningState(c, ComponentName(c, LockTileService::class.java)) }
    }

    fun setAddress(c: Context, h: String, p: Int) {
        host = h
        port = p
        prefs(c).edit().putString("pc_host", h).putInt("pc_port", p).apply()
        lastStatus = null
    }

    fun setToken(c: Context, t: String) {
        token = t.trim()
        hasToken = token.isNotEmpty()
        Secret.write(c, "pc_token", token)
        lastStatus = null
    }

    fun setAdminKey(c: Context, k: String) {
        adminKey = k.trim()
        hasAdminKey = adminKey.isNotEmpty()
        Secret.write(c, "pc_admin", adminKey)
    }

    fun setPowerMode(c: Context, m: PowerMode) {
        powerMode = m
        prefs(c).edit().putString("pc_power", m.id).apply()
    }

    fun setVolume(c: Context, v: Int) {
        volume = v
        prefs(c).edit().putInt("pc_volume", v).apply()
    }

    fun pair(c: Context, p: PcPairing) {
        setAddress(c, p.host, p.port)
        setToken(c, p.token)
        if (p.adminKey.isNotEmpty()) setAdminKey(c, p.adminKey)
        if (!enabled) setEnabled(c, true)
    }

    /** Masked token for the Settings row: •••• + the last 3 characters. */
    fun tokenHint(): String = if (token.length <= 3) "••••" else "••••" + token.takeLast(3)

    /** Is the phone on the laptop's /24 (the Windows hotspot)? null if it can't tell. */
    private fun onHotspot(): Boolean? = runCatching {
        val prefix = host.substringBeforeLast('.') + "."
        if (host.startsWith("127.")) return@runCatching true
        val cm = app.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        cm.allNetworks.any { n ->
            cm.getLinkProperties(n)?.linkAddresses.orEmpty().any { la ->
                val a = la.address
                a is Inet4Address && a.hostAddress?.startsWith(prefix) == true
            }
        }
    }.getOrNull()

    /** The touchpad stream, signed with the token; null without one. Opened by [PcTouchpad]. */
    fun mouseStream(onEnd: (PcMouseStream, Throwable?, PcMouseProto.Bye?) -> Unit): PcMouseStream? {
        if (token.isEmpty()) return null
        val headers = PcSign.headers(token, PcMouseProto.PATH, "", System.currentTimeMillis() / 1000)
        return PcMouseStream(host, port, headers, onEnd)
    }

    /** No answer at all: unreachable, not on the hotspot, or locked out. */
    fun errorResult(e: Throwable): PcResult = PcResult.fromError(e, onHotspot())

    /** Sends one command line. Never retried: a signed request is single use. */
    suspend fun send(command: String, admin: Boolean = false, dry: Boolean = false, force: Boolean = false): PcResult {
        transport?.let { return it(command, admin, dry, force) }
        val key = if (admin) adminKey else token
        if (key.isEmpty()) return PcResult(PcKind.NotConfigured)
        val req = PcRequest.of(command, admin, dry, force)
        if (req.target.length > PcRequest.MAX_TARGET) return PcResult(PcKind.TooLong)
        val h = host
        val p = port
        return withContext(Dispatchers.IO) {
            try {
                val reply = PcHttp.get(h, p, req, PcSign.headers(key, req.path, req.query, System.currentTimeMillis() / 1000))
                PcResult.fromHttp(reply.code, reply.body, admin)
            } catch (e: Exception) {
                PcResult.fromError(e, onHotspot())
            }
        }
    }

    /** `/info`, signed with the token. */
    suspend fun info(): Pair<PcResult, PcInfo?> {
        val r = send("info")
        val info = if (r.ok) PcInfo.parse(r.text) else null
        val res = if (r.ok && info == null) PcResult(PcKind.Failed, r.code, "bad /info") else r
        lastStatus = res
        return res to info
    }

    /** Settings › Test: ping, then a dry run of the power button's laptop command. */
    suspend fun test(): PcResult {
        val ping = send("ping")
        lastStatus = ping
        if (!ping.ok) return ping
        val cmd = powerMode.laptop ?: "sleep"
        val dry = send(cmd, dry = true, force = true)
        lastStatus = if (dry.ok) ping else dry
        return dry
    }

    /** Laptop command with snackbar feedback: progress, then the laptop's reply. 409 busy offers Force. */
    fun run(c: Context, label: String, command: String, admin: Boolean = false, force: Boolean = false, onDone: (PcResult) -> Unit = {}) {
        val id = PcFeedback.working(label)
        scope.launch {
            val r = send(command, admin = admin, force = force)
            if (r.kind == PcKind.Busy && !force) {
                PcFeedback.busy(id, c.getString(R.string.pc_in_use), r.text) {
                    PcFeedback.askForce = PcFeedback.ForceAsk(label, command, admin)
                }
            } else {
                PcFeedback.done(id, r, if (r.ok) label else describe(c, r))
            }
            onDone(r)
        }
    }

    /** One short sentence for the user: what happened and what to do. */
    fun describe(c: Context, r: PcResult): String = when (r.kind) {
        PcKind.Ok -> r.text
        PcKind.Unreachable -> c.getString(R.string.pc_e_unreachable)
        PcKind.NotOnHotspot -> c.getString(R.string.pc_e_hotspot)
        PcKind.LockedOut -> c.getString(R.string.pc_e_lockout)
        PcKind.BadToken -> c.getString(R.string.pc_e_token)
        PcKind.BadAdminKey -> c.getString(R.string.pc_e_admin_key)
        PcKind.Clock -> c.getString(R.string.pc_e_clock)
        PcKind.Paused -> c.getString(R.string.pc_e_paused, r.text)
        PcKind.Away -> c.getString(R.string.pc_e_away)
        PcKind.Refused -> c.getString(R.string.pc_e_refused, r.text)
        PcKind.Busy -> c.getString(R.string.pc_in_use) + " · " + r.text
        PcKind.Unknown -> c.getString(R.string.pc_e_unknown, r.text)
        PcKind.Failed -> c.getString(R.string.pc_e_failed, r.text)
        PcKind.NotConfigured -> c.getString(R.string.pc_e_setup)
        PcKind.TooLong -> c.getString(R.string.pc_e_too_long)
    }
}

/**
 * The phone's power button (remote pad): Fire TV sleep, the laptop, or both, as chosen in Settings.
 * TV first, then the laptop. Without laptop control it is the plain Fire TV sleep / wake key.
 */
object PowerButton {
    fun press(c: Context, ask: () -> Unit) {
        val mode = if (PcLink.ready) PcLink.powerMode else PowerMode.TV
        if (mode == PowerMode.ASK) ask() else run(c, mode)
    }

    fun run(c: Context, mode: PowerMode) {
        val laptop = mode.laptop
        if (laptop == null) {
            TvLink.power()
            return
        }
        PcLink.scope.launch {
            if (mode.tv) {
                TvLink.sleepTv()
                delay(400)
            }
            PcLink.run(c, c.getString(labelFor(laptop)), laptop)
        }
    }

    fun labelFor(cmd: String) = when (cmd) {
        "hibernate" -> R.string.pc_hibernate
        "auto" -> R.string.pc_auto
        else -> R.string.pc_sleep
    }
}

/** What the snackbar shows: one message that goes from "working" to its result in place. */
object PcFeedback {
    enum class State { Working, Ok, Error, Busy }
    data class Msg(val id: Long, val state: State, val text: String, val detail: String = "", val action: (() -> Unit)? = null)
    data class ForceAsk(val label: String, val command: String, val admin: Boolean)

    var current by mutableStateOf<Msg?>(null)
    var askForce by mutableStateOf<ForceAsk?>(null)
    private var next = 1L

    fun working(label: String): Long {
        val id = next++
        current = Msg(id, State.Working, label)
        return id
    }

    fun done(id: Long, r: PcResult, text: String) {
        current = Msg(id, if (r.ok) State.Ok else State.Error, text, if (r.ok) r.text.lineSequence().firstOrNull().orEmpty() else "")
    }

    fun busy(id: Long, text: String, detail: String, force: () -> Unit) {
        current = Msg(id, State.Busy, text, detail, force)
    }

    fun show(ok: Boolean, text: String) {
        current = Msg(next++, if (ok) State.Ok else State.Error, text)
    }

    fun dismiss(id: Long) {
        if (current?.id == id) current = null
    }
}

/** Token and admin key, encrypted with a key that never leaves the phone's keystore. */
private object Secret {
    private const val ALIAS = "fireremote_pc"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    private fun prefs(c: Context) = c.getSharedPreferences("fireremote", Context.MODE_PRIVATE)

    fun write(c: Context, name: String, value: String) {
        if (value.isEmpty()) {
            prefs(c).edit().remove(name).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs(c).edit().putString(name, Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }

    fun read(c: Context, name: String): String = runCatching {
        val data = Base64.decode(prefs(c).getString(name, null) ?: return "", Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        }
        String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8)
    }.getOrDefault("")
}
