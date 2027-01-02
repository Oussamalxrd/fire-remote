// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates from the app's GitHub releases: the newest release asset named FireRemote-Phone-<version>.apk.
 * Checked when the app opens (at most every 12 hours) or by hand in Settings. Installing downloads the APK,
 * checks it is this app, newer, and signed with the same key, then hands it to Android's installer.
 * Android asks to confirm, except on Android 12+ once the app has installed its own update before.
 */
object Updater {
    /** Forks: point this at your own repository. */
    const val REPO = "Oussamalxrd/fire-remote"
    const val SOURCE = "https://github.com/$REPO"
    private const val EVERY_MS = 12 * 60 * 60 * 1000L
    private val ASSET = Regex("""^FireRemote-Phone-(\d+(?:\.\d+)*)\.apk$""")
    const val ACTION_STATUS = "app.fireremote.phone.UPDATE_STATUS"

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object Latest : State
        data class Available(val version: String, val url: String) : State
        data class Downloading(val percent: Int) : State
        data object Installing : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Last offer seen, so a failed install can be retried from the banner. */
    @Volatile private var offer: State.Available? = null
    val hasOffer get() = offer != null

    /** The releases are for the real app: "Fire Remote Test" (the debug build) is another app and can't install them. */
    fun available(c: Context) = c.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0

    private fun prefs(c: Context) = c.getSharedPreferences("fireremote", Context.MODE_PRIVATE)
    fun auto(c: Context) = prefs(c).getBoolean("autoUpdate", true)
    fun setAuto(c: Context, on: Boolean) = prefs(c).edit().putBoolean("autoUpdate", on).apply()

    fun installedVersion(c: Context): String =
        runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: "0"

    /** On app start: check if it's on and the last check is old enough. */
    fun maybeCheck(c: Context) {
        val app = c.applicationContext
        if (!available(app) || !auto(app) || System.currentTimeMillis() - prefs(app).getLong("lastUpdateCheck", 0) < EVERY_MS) return
        check(app)
    }

    fun check(c: Context) {
        val app = c.applicationContext
        if (_state.value is State.Checking || _state.value is State.Downloading || _state.value is State.Installing) return
        _state.value = State.Checking
        scope.launch {
            _state.value = try {
                val found = newest(fetch("https://api.github.com/repos/$REPO/releases?per_page=20"))
                prefs(app).edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
                if (found != null && newer(found.first, installedVersion(app))) {
                    State.Available(found.first, found.second).also { offer = it }
                } else {
                    State.Latest
                }
            } catch (e: Exception) {
                State.Failed(app.getString(R.string.upd_failed, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    /** The highest FireRemote-Phone-x.y.apk in the releases JSON: version and download URL. */
    fun newest(json: String): Pair<String, String>? {
        val releases = JSONArray(json)
        var best: Pair<String, String>? = null
        for (i in 0 until releases.length()) {
            val r = releases.getJSONObject(i)
            if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue
            val assets = r.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val a = assets.getJSONObject(j)
                val v = ASSET.find(a.optString("name"))?.groupValues?.get(1) ?: continue
                val url = a.optString("browser_download_url").takeIf { it.startsWith("https://") } ?: continue
                if (best == null || newer(v, best.first)) best = v to url
            }
        }
        return best
    }

    /** "1.10" is newer than "1.9"; "1.7.1" newer than "1.7". */
    fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    private fun fetch(url: String): String {
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 10_000
        con.readTimeout = 15_000
        con.setRequestProperty("Accept", "application/vnd.github+json")
        con.setRequestProperty("User-Agent", "FireRemote-Android")
        try {
            if (con.responseCode != 200) throw IllegalStateException("GitHub HTTP ${con.responseCode}")
            return con.inputStream.bufferedReader().use { it.readText() }
        } finally {
            con.disconnect()
        }
    }

    fun install(c: Context) {
        val app = c.applicationContext
        val o = offer ?: return
        if (_state.value is State.Downloading || _state.value is State.Installing) return
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            // One-time switch: Settings › Install unknown apps › Fire Remote.
            runCatching {
                c.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            _state.value = State.Failed(app.getString(R.string.upd_allow))
            return
        }
        _state.value = State.Downloading(0)
        scope.launch {
            try {
                val file = File(app.cacheDir, "update.apk")
                download(o.url, file)
                verify(app, file)
                _state.value = State.Installing
                commit(app, file)
            } catch (e: Exception) {
                _state.value = State.Failed(app.getString(R.string.upd_failed, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun download(url: String, to: File) {
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 15_000
        con.readTimeout = 30_000
        con.setRequestProperty("User-Agent", "FireRemote-Android")
        try {
            if (con.responseCode != 200) throw IllegalStateException("HTTP ${con.responseCode}")
            val total = con.contentLengthLong
            var done = 0L
            con.inputStream.use { inp ->
                to.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) _state.value = State.Downloading((done * 100 / total).toInt())
                    }
                }
            }
        } finally {
            con.disconnect()
        }
    }

    /** What the check looks at, of the installed app and of the downloaded file. */
    class Signed(val packageName: String, val code: Long, val signers: Set<String>)

    /**
     * How to ask for the signature of a file. Android 9, 10 and the first Android 13 read it only for the old GET_SIGNATURES,
     * but put it where GET_SIGNING_CERTIFICATES wants it: so both. Android 8 only knows the old one.
     */
    @Suppress("DEPRECATION")
    fun fileFlags(sdk: Int): Int =
        if (sdk >= 28) PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES else PackageManager.GET_SIGNATURES

    /**
     * Same package, newer version, same signing key as the installed app: anything else is refused.
     * Only if no signature can be read from the file does Android's installer decide: it refuses another key itself.
     */
    fun genuine(new: Signed?, cur: Signed): Boolean =
        new != null && new.packageName == cur.packageName && new.code > cur.code &&
            (new.signers.isEmpty() || new.signers == cur.signers)

    @Suppress("DEPRECATION")
    private fun verify(c: Context, apk: File) {
        val pm = c.packageManager
        val mine = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val cur = signed(pm.getPackageInfo(c.packageName, mine))
        val new = pm.getPackageArchiveInfo(apk.path, fileFlags(Build.VERSION.SDK_INT))?.let(::signed)
        if (!genuine(new, cur)) throw IllegalStateException(c.getString(R.string.upd_bad_file))
    }

    @Suppress("DEPRECATION")
    private fun signed(p: PackageInfo): Signed {
        val new = Build.VERSION.SDK_INT >= 28
        val sigs = if (new) p.signingInfo?.apkContentsSigners else p.signatures
        return Signed(
            p.packageName,
            if (new) p.longVersionCode else p.versionCode.toLong(),
            sigs.orEmpty().map { it.toCharsString() }.toSet(),
        )
    }

    private fun commit(c: Context, apk: File) {
        val installer = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("fireremote.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                s.fsync(out)
            }
            val intent = Intent(c, UpdateReceiver::class.java).setAction(ACTION_STATUS)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(c, id, intent, flags).intentSender)
        }
    }

    fun failed(message: String) {
        _state.value = State.Failed(message)
    }

    fun dismiss() {
        _state.value = State.Idle
    }
}

/** Android's answer to an update session: ask the user to confirm, or report a failure. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm == null) {
                    Updater.failed(context.getString(R.string.upd_failed, "no confirm screen"))
                } else {
                    runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { Updater.failed(context.getString(R.string.upd_failed, it.message ?: "")) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.dismiss()
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.dismiss()
            else -> Updater.failed(
                context.getString(R.string.upd_failed, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"),
            )
        }
    }
}

/** Banner under the status bar while an update is on offer, downloading or failed. */
@Composable
fun UpdateBanner() {
    val ctx = LocalContext.current
    val s by Updater.state.collectAsStateWithLifecycle()
    val shown = s is Updater.State.Available || s is Updater.State.Downloading || s is Updater.State.Installing ||
        (s is Updater.State.Failed && Updater.hasOffer)
    AnimatedVisibility(shown) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp)).background(C.Surface).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.SystemUpdate, null, tint = C.Accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                val text = when (val v = s) {
                    is Updater.State.Available -> stringResource(R.string.upd_available, v.version)
                    is Updater.State.Downloading -> stringResource(R.string.upd_downloading, v.percent)
                    is Updater.State.Installing -> stringResource(R.string.upd_installing)
                    is Updater.State.Failed -> v.message
                    else -> ""
                }
                Text(text, color = C.Text, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 2)
                when (s) {
                    is Updater.State.Available, is Updater.State.Failed -> {
                        TextButton(onClick = { Updater.dismiss() }) { Text(stringResource(R.string.upd_later), color = C.SubText) }
                        TextButton(onClick = { Updater.install(ctx) }) { Text(stringResource(R.string.upd_install), color = C.Accent) }
                    }
                    else -> {}
                }
            }
            (s as? Updater.State.Downloading)?.let {
                LinearProgressIndicator(
                    progress = { it.percent / 100f }, color = C.Accent, trackColor = C.Ring,
                    modifier = Modifier.fillMaxWidth().padding(end = 10.dp, top = 4.dp, bottom = 4.dp),
                )
            }
        }
    }
}
