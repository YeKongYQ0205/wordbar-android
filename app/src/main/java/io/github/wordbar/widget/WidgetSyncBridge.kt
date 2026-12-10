package io.github.wordbar.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import io.github.wordbar.engine.WidgetSyncBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DebouncedWidgetSyncBridge(
    private val scope: CoroutineScope,
    private val debounceMs: Long = 150L,
    private val performSync: suspend () -> Unit,
) : WidgetSyncBridge {

    private var pendingJob: Job? = null

    override fun requestSync() {
        synchronized(this) {
            pendingJob?.cancel()
            pendingJob = scope.launch {
                delay(debounceMs)
                runCatching { performSync() }
            }
        }
    }
}

object GlanceWidgetSyncHelper {
    suspend fun hasAnyWidgets(context: Context): Boolean {
        val manager = GlanceAppWidgetManager(context.applicationContext)
        val compactIds = runCatching { manager.getGlanceIds(WordBarCompactWidget::class.java) }.getOrDefault(emptyList())
        val cardIds = runCatching { manager.getGlanceIds(WordBarCardWidget::class.java) }.getOrDefault(emptyList())
        return compactIds.isNotEmpty() || cardIds.isNotEmpty()
    }

    suspend fun syncAllIfPresent(context: Context) {
        val appContext = context.applicationContext
        val manager = GlanceAppWidgetManager(appContext)
        val compactIds = runCatching { manager.getGlanceIds(WordBarCompactWidget::class.java) }.getOrDefault(emptyList())
        if (compactIds.isNotEmpty()) {
            WordBarCompactWidget().updateAll(appContext)
        }
        val cardIds = runCatching { manager.getGlanceIds(WordBarCardWidget::class.java) }.getOrDefault(emptyList())
        if (cardIds.isNotEmpty()) {
            WordBarCardWidget().updateAll(appContext)
        }
    }
}
