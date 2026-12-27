// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TvLink.init(this)
        PcLink.init(this)
        pairingFrom(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            RemoteApp()
            // Status and navigation bar icons follow the app's theme.
            val dark = C.dark
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
        }
    }

    // hwd://pair?... from the tray's Pairing QR, scanned with the phone's camera app: asks before saving.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pairingFrom(intent)
    }

    private fun pairingFrom(intent: Intent?) {
        intent?.getStringExtra(EXTRA_SHARE)?.let {
            intent.removeExtra(EXTRA_SHARE)
            TvLink.share(it)
        }
        val data = intent?.data?.toString() ?: return
        PcPairing.parse(data)?.let { PcLink.pendingPairing = it }
    }

    override fun onStart() {
        super.onStart()
        TvLink.setForeground(true)
        if (!TvLink.userStopped) connect(this)
        Updater.maybeCheck(this)
    }

    override fun onStop() {
        TvLink.setForeground(false)
        super.onStop()
    }

    // The phone's volume buttons change the TV's volume while the remote is open and connected.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            TvLink.isOnline && UiPrefs.volumeKeys
        ) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                TvLink.key(code)
                buzz(window.decorView)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val EXTRA_SHARE = "app.fireremote.phone.SHARE"

        fun connect(c: Context) {
            TvLink.init(c)
            val d = Devices.current() ?: return   // nothing saved yet: Devices opens and searches
            TvLink.start(d.host, d.port)
            RemoteService.start(c)
        }
    }
}
