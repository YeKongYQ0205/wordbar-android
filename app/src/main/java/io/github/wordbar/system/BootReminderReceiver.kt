package io.github.wordbar.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import io.github.wordbar.WordBarApplication
import io.github.wordbar.overlay.OverlayWordService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        val app = context.applicationContext as? WordBarApplication
        if (app == null) {
            pendingResult.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.container.settingsRepository.getCurrent()
                if (settings.bootReminder && Settings.canDrawOverlays(context.applicationContext)) {
                    // Android 15+ prohibits background FGS start without an already-visible overlay;
                    // post a one-tap notification routed through MainActivity so resuming is always crash-free.
                    OverlayWordService.postResumeReminderNotification(context.applicationContext)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
