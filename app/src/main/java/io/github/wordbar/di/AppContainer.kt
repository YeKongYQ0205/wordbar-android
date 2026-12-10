package io.github.wordbar.di

import android.content.Context
import androidx.room.withTransaction
import io.github.wordbar.data.RoomWordRepository
import io.github.wordbar.data.WordRepository
import io.github.wordbar.data.catalog.CatalogDatabase
import io.github.wordbar.data.prefs.DataStoreSettingsRepository
import io.github.wordbar.data.prefs.SettingsRepository
import io.github.wordbar.data.user.UserDatabase
import io.github.wordbar.engine.AndroidSpeechEngine
import io.github.wordbar.engine.DefaultWordPlaybackCoordinator
import io.github.wordbar.engine.StudyQueueEngine
import io.github.wordbar.engine.WidgetSyncBridge
import io.github.wordbar.engine.WordPlaybackCoordinator
import io.github.wordbar.widget.DebouncedWidgetSyncBridge
import io.github.wordbar.widget.GlanceWidgetSyncHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val catalogDatabase: CatalogDatabase by lazy { CatalogDatabase.create(appContext) }
    val userDatabase: UserDatabase by lazy { UserDatabase.create(appContext) }

    val wordRepository: WordRepository by lazy {
        RoomWordRepository(
            catalogDao = catalogDatabase.catalogDao(),
            userDao = userDatabase.userDao(),
            runInUserTransaction = { block -> userDatabase.withTransaction { block() } },
        )
    }

    val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(appContext)
    }

    val speechEngine: AndroidSpeechEngine by lazy {
        AndroidSpeechEngine(appContext)
    }

    val queueEngine: StudyQueueEngine by lazy {
        StudyQueueEngine()
    }

    val widgetSyncBridge: WidgetSyncBridge by lazy {
        DebouncedWidgetSyncBridge(
            scope = appScope,
            debounceMs = 150L,
            performSync = { GlanceWidgetSyncHelper.syncAllIfPresent(appContext) },
        )
    }

    val coordinatorImpl: DefaultWordPlaybackCoordinator by lazy {
        DefaultWordPlaybackCoordinator(
            repository = wordRepository,
            settingsRepository = settingsRepository,
            queueEngine = queueEngine,
            speechEngine = speechEngine,
            widgetSyncBridge = widgetSyncBridge,
        )
    }

    val coordinator: WordPlaybackCoordinator
        get() = coordinatorImpl
}
