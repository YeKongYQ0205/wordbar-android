package io.github.wordbar.overlay

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager

class ScreenStateReceiver(
    private val onScreenActiveChanged: (isInteractive: Boolean, isKeyguardLocked: Boolean) -> Unit,
) : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        val pm = context?.getSystemService(PowerManager::class.java)
        val km = context?.getSystemService(KeyguardManager::class.java)
        when (action) {
            Intent.ACTION_SCREEN_OFF -> onScreenActiveChanged(false, km?.isKeyguardLocked ?: true)
            Intent.ACTION_SCREEN_ON -> onScreenActiveChanged(pm?.isInteractive ?: true, km?.isKeyguardLocked ?: false)
            Intent.ACTION_USER_PRESENT -> onScreenActiveChanged(pm?.isInteractive ?: true, false)
        }
    }

    companion object {
        fun createIntentFilter(): IntentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
    }
}
