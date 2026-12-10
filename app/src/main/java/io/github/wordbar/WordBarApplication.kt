package io.github.wordbar

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import io.github.wordbar.di.AppContainer

class WordBarApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val overlayChannel = NotificationChannel(
            CHANNEL_OVERLAY,
            getString(R.string.channel_overlay_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.channel_overlay_desc)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDER,
            getString(R.string.channel_reminder_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = getString(R.string.channel_reminder_desc)
        }
        manager.createNotificationChannel(overlayChannel)
        manager.createNotificationChannel(reminderChannel)
    }

    companion object {
        const val CHANNEL_OVERLAY = "wordbar_overlay_service"
        const val CHANNEL_REMINDER = "wordbar_boot_reminder"
    }
}
