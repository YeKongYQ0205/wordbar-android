package io.github.wordbar.system

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import io.github.wordbar.WordBarApplication
import io.github.wordbar.overlay.OverlayWordService
import io.github.wordbar.ui.MainActivity
import kotlinx.coroutines.launch

class WordBarTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        val container = (application as WordBarApplication).container
        val coordinator = container.coordinator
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
            val wrapper = PendingIntentActivityWrapper(
                this,
                31,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT,
                false,
            )
            TileServiceCompat.startActivityAndCollapse(this, wrapper)
            return
        }

        container.appScope.launch {
            coordinator.ensureInitialized()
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
