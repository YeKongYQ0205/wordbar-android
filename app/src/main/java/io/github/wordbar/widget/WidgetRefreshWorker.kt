package io.github.wordbar.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.wordbar.WordBarApplication
import java.util.concurrent.TimeUnit

class WidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? WordBarApplication ?: return Result.success()
        if (!GlanceWidgetSyncHelper.hasAnyWidgets(app)) {
            cancel(app)
            return Result.success()
        }
        val coordinator = app.container.coordinator
        coordinator.ensureInitialized()
        // Only auto-rotate home widget when overlay is NOT actively cycling words;
        // never trigger auto-speak from a background WorkManager tick.
        if (!coordinator.snapshot.value.isOverlayRunning) {
            coordinator.nextWord(
                recordStudyProgress = false,
                allowAutoSpeak = false,
                syncWidgetImmediately = true,
            )
        } else {
            GlanceWidgetSyncHelper.syncAllIfPresent(app)
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "wordbar_widget_periodic_refresh"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
