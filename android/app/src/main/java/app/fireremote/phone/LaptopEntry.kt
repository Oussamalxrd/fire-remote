// Fire Remote. Copyright (C) 2026 Oussamalxrd. SPDX-License-Identifier: AGPL-3.0-only
package app.fireremote.phone

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlinx.coroutines.launch

/** Quick Settings tile "Lock laptop": one tap, the normal token, an instant lock (no countdown). */
class LockTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        PcLink.init(this)
        show(getString(R.string.tile_label), if (PcLink.ready) null else getString(R.string.tile_off))
    }

    override fun onClick() {
        super.onClick()
        PcLink.init(this)
        if (!PcLink.ready) {
            Toast.makeText(this, R.string.pc_e_setup, Toast.LENGTH_SHORT).show()
            return
        }
        show(getString(R.string.tile_locking), null, Tile.STATE_ACTIVE)
        PcLink.scope.launch {
            val r = PcLink.send("lock")
            val text = if (r.ok) getString(R.string.tile_locked) else PcLink.describe(this@LockTileService, r)
            show(getString(R.string.tile_label), if (r.ok) getString(R.string.tile_locked) else getString(R.string.tile_failed))
            Toast.makeText(this@LockTileService, text, Toast.LENGTH_SHORT).show()
        }
    }

    private fun show(label: String, sub: String?, state: Int = if (PcLink.ready) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE) {
        val t = qsTile ?: return
        t.label = label
        if (android.os.Build.VERSION.SDK_INT >= 29) t.subtitle = sub
        t.icon = Icon.createWithResource(this, R.drawable.ic_tile_lock)
        t.state = state
        t.updateTile()
    }
}

/**
 * Share sheet › "Send to laptop clipboard" (plain text). Enabled only while Settings › Laptop is on.
 * No screen of its own: it sends, says what happened, and closes.
 */
class ShareToLaptopActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PcLink.init(this)
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        val app = applicationContext
        when {
            !PcLink.ready -> Toast.makeText(app, R.string.pc_e_setup, Toast.LENGTH_LONG).show()
            text.isEmpty() -> Toast.makeText(app, R.string.share_empty, Toast.LENGTH_SHORT).show()
            !PcInput.clipFits(text) -> Toast.makeText(app, R.string.pc_e_too_long, Toast.LENGTH_LONG).show()
            else -> {
                Toast.makeText(app, R.string.share_sending, Toast.LENGTH_SHORT).show()
                PcLink.scope.launch {
                    val r = PcLink.send("clip $text")
                    Toast.makeText(app, if (r.ok) app.getString(R.string.share_done) else PcLink.describe(app, r), Toast.LENGTH_LONG).show()
                }
            }
        }
        finish()
    }
}

/**
 * Share sheet › "Send to TV": opens the remote (connecting if needed), then a link opens on the TV
 * and other text is typed there. Works for whichever saved device is selected.
 */
class ShareToTvActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        if (text.isEmpty()) {
            Toast.makeText(applicationContext, R.string.share_empty, Toast.LENGTH_SHORT).show()
        } else {
            TvLink.userStopped = false
            startActivity(
                Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_SHARE, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
    }
}
