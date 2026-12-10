package io.github.wordbar.system

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.wordbar.WordBarApplication
import io.github.wordbar.overlay.OverlayWordService
import io.github.wordbar.ui.MainActivity

class WordBarTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val coordinator = (application as WordBarApplication).container.coordinator
        val running = coordinator.snapshot.value.isOverlayRunning
        if (running) {
            OverlayWordService.stop(this)
            updateTile(active = false)
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    31,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }

        val started = OverlayWordService.startSafely(this)
        updateTile(active = started)
    }

    private fun refreshTileState() {
        val running = (application as WordBarApplication).container.coordinator.snapshot.value.isOverlayRunning
        updateTile(active = running)
    }

    private fun updateTile(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "运行中" else "已关闭"
        }
        tile.updateTile()
    }
}
