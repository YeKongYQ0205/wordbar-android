package io.github.wordbar.engine

import io.github.wordbar.data.WordRepository
import io.github.wordbar.data.prefs.SettingsRepository
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlaybackSnapshot
import io.github.wordbar.model.VirtualDictKeys
import io.github.wordbar.model.WordEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface WidgetSyncBridge {
    fun requestSync()
}

object NoOpWidgetSyncBridge : WidgetSyncBridge {
    override fun requestSync() = Unit
}

interface WordPlaybackCoordinator {
    val snapshot: StateFlow<PlaybackSnapshot>
    val settings: StateFlow<DisplaySettings>
    suspend fun ensureInitialized()
    suspend fun updateSettings(transform: (DisplaySettings) -> DisplaySettings): DisplaySettings
    suspend fun switchDict(dictKey: String)
    suspend fun nextWord(countAsShown: Boolean = true): WordEntry?
    suspend fun prevWord(): WordEntry?
    suspend fun markMastery(wordLower: String, status: MasteryStatus)
    suspend fun markMasteryAndNext(expectedWordLower: String, status: MasteryStatus): WordEntry?
    suspend fun toggleFavorite(wordLower: String): Boolean
    fun setPaused(paused: Boolean)
    fun togglePaused()
    fun setOverlayRunning(running: Boolean)
    fun speakCurrent(accentOverride: Accent? = null)
    fun clearToast()
    suspend fun resetAllProgress()
    suspend fun refreshAfterExternalDataChange()
}

class DefaultWordPlaybackCoordinator(
    private val repository: WordRepository,
    private val settingsRepository: SettingsRepository,
    private val queueEngine: StudyQueueEngine,
    private val speechEngine: SpeechEngine,
    @Volatile var widgetSyncBridge: WidgetSyncBridge = NoOpWidgetSyncBridge,
) : WordPlaybackCoordinator {

    private val mutex = Mutex()
    private var initialized = false
    private var currentDictName: String = "大学英语四级"

    private val _settings = MutableStateFlow(DisplaySettings())
    override val settings: StateFlow<DisplaySettings> = _settings.asStateFlow()

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    override suspend fun ensureInitialized() = mutex.withLock {
        if (initialized) return
        val loaded = settingsRepository.getCurrent()
        _settings.value = loaded
        reloadQueueLocked(loaded, restoreLastWord = true)
        initialized = true
    }

    override suspend fun updateSettings(
        transform: (DisplaySettings) -> DisplaySettings,
    ): DisplaySettings = mutex.withLock {
        val old = if (initialized) _settings.value else settingsRepository.getCurrent()
        val updated = settingsRepository.update(transform)
        _settings.value = updated
        if (!initialized) {
            reloadQueueLocked(updated, restoreLastWord = true)
            initialized = true
        } else {
            val dictChanged = updated.dictKey != old.dictKey
            val queueRuleChanged = updated.playOrder != old.playOrder ||
                updated.skipKnown != old.skipKnown ||
                updated.boostUnknown != old.boostUnknown
            if (dictChanged) {
                reloadQueueLocked(updated, restoreLastWord = false)
            } else if (queueRuleChanged) {
                val curId = queueEngine.currentId()
                reloadQueueLocked(updated, restoreLastWord = false)
                if (curId != null) queueEngine.seekTo(curId)
                publishCurrentLocked(updated, toast = null)
            } else {
                _snapshot.update { it.copy(dailyGoal = updated.dailyGoal) }
            }
        }
        widgetSyncBridge.requestSync()
        updated
    }

    override suspend fun switchDict(dictKey: String) {
        updateSettings { it.copy(dictKey = dictKey, lastWordId = -1L) }
    }

    override suspend fun nextWord(countAsShown: Boolean): WordEntry? = mutex.withLock {
        ensureInitLocked()
        val cfg = _settings.value
        val (_, wrapped) = queueEngine.nextId()
        if (countAsShown && queueEngine.currentId() != null) {
            repository.incrementShown(delta = 1)
        }
        var toast: String? = null
        if (wrapped) {
            reloadQueueLocked(cfg, restoreLastWord = false)
            if (queueEngine.fellBackBecauseAllKnown) {
                toast = "本词库已全部掌握，开启新一轮复习"
            }
        }
        val word = publishCurrentLocked(cfg, toast = toast)
        persistLastWordIdLocked(word?.id ?: -1L)
        if (word != null && cfg.autoSpeak && !cfg.hidePron) {
            speechEngine.speak(word.word, cfg.accent, cfg.duckAudio)
        }
        widgetSyncBridge.requestSync()
        word
    }

    override suspend fun prevWord(): WordEntry? = mutex.withLock {
        ensureInitLocked()
        val cfg = _settings.value
        queueEngine.prevId()
        val word = publishCurrentLocked(cfg, toast = null)
        persistLastWordIdLocked(word?.id ?: -1L)
        if (word != null && cfg.autoSpeak && !cfg.hidePron) {
            speechEngine.speak(word.word, cfg.accent, cfg.duckAudio)
        }
        widgetSyncBridge.requestSync()
        word
    }

    override suspend fun markMastery(wordLower: String, status: MasteryStatus) = mutex.withLock {
        ensureInitLocked()
        markMasteryLocked(wordLower, status)
        widgetSyncBridge.requestSync()
    }

    override suspend fun markMasteryAndNext(
        expectedWordLower: String,
        status: MasteryStatus,
    ): WordEntry? = mutex.withLock {
        ensureInitLocked()
        val cur = _snapshot.value.currentWord ?: return@withLock null
        val normalized = expectedWordLower.trim().lowercase()
        if (cur.wordLower != normalized) {
            return@withLock cur
        }
        val msg = markMasteryLocked(normalized, status)
        val cfg = _settings.value
        val (_, wrapped) = queueEngine.nextId()
        if (queueEngine.currentId() != null) {
            repository.incrementShown(delta = 1)
        }
        var toast = msg
        if (wrapped) {
            reloadQueueLocked(cfg, restoreLastWord = false)
            if (queueEngine.fellBackBecauseAllKnown) {
                toast = "本词库已全部掌握，开启新一轮复习"
            }
        }
        val next = publishCurrentLocked(cfg, toast = toast)
        persistLastWordIdLocked(next?.id ?: -1L)
        if (next != null && cfg.autoSpeak && !cfg.hidePron) {
            speechEngine.speak(next.word, cfg.accent, cfg.duckAudio)
        }
        widgetSyncBridge.requestSync()
        next
    }

    private suspend fun markMasteryLocked(wordLower: String, status: MasteryStatus): String {
        val cfg = _settings.value
        val updated = repository.markMastery(wordLower, status)
        val cur = _snapshot.value.currentWord
        val msg = when (status) {
            MasteryStatus.KNOWN -> "已标记为认识 ✓"
            MasteryStatus.UNKNOWN -> "已标记为不熟悉 ✗"
            MasteryStatus.NEW -> "已重置为未学"
        }
        if (cur != null && cur.wordLower == updated.wordLower) {
            if (status == MasteryStatus.UNKNOWN && cfg.boostUnknown) {
                queueEngine.enqueueSoon(cur.id)
            }
            _snapshot.update { it.copy(currentProgress = updated, toastMessage = msg) }
        }
        return msg
    }

    override suspend fun toggleFavorite(wordLower: String): Boolean = mutex.withLock {
        ensureInitLocked()
        val updated = repository.toggleFavorite(wordLower)
        val cur = _snapshot.value.currentWord
        if (cur != null && cur.wordLower == updated.wordLower) {
            val msg = if (updated.isFavorite) "已加入收藏 ★" else "已取消收藏"
            _snapshot.update { it.copy(currentProgress = updated, toastMessage = msg) }
        }
        widgetSyncBridge.requestSync()
        updated.isFavorite
    }

    override fun setPaused(paused: Boolean) {
        if (paused) speechEngine.stop()
        _snapshot.update { it.copy(isPaused = paused) }
    }

    override fun togglePaused() {
        setPaused(!_snapshot.value.isPaused)
    }

    override fun setOverlayRunning(running: Boolean) {
        _snapshot.update { it.copy(isOverlayRunning = running) }
    }

    override fun speakCurrent(accentOverride: Accent?) {
        val cfg = _settings.value
        if (cfg.hidePron) return
        val word = _snapshot.value.currentWord?.word ?: return
        when (speechEngine.availability.value) {
            TtsAvailability.MISSING_ENGLISH_VOICE -> {
                _snapshot.update { it.copy(toastMessage = "缺少英文语音包，请到设置页安装") }
                return
            }
            TtsAvailability.UNAVAILABLE -> {
                _snapshot.update { it.copy(toastMessage = "当前设备暂不支持系统语音引擎") }
                return
            }
            TtsAvailability.INITIALIZING, TtsAvailability.READY -> Unit
        }
        speechEngine.speak(word, accentOverride ?: cfg.accent, cfg.duckAudio)
    }

    override fun clearToast() {
        _snapshot.update { it.copy(toastMessage = null) }
    }

    override suspend fun resetAllProgress() = mutex.withLock {
        ensureInitLocked()
        repository.resetAllLearningData()
        val cfg = _settings.value
        val nextCfg = if (VirtualDictKeys.isVirtual(cfg.dictKey)) {
            settingsRepository.update { it.copy(dictKey = "CET4", lastWordId = -1L) }
        } else {
            cfg
        }
        _settings.value = nextCfg
        reloadQueueLocked(nextCfg, restoreLastWord = false)
        widgetSyncBridge.requestSync()
    }

    override suspend fun refreshAfterExternalDataChange() = mutex.withLock {
        val cfg = settingsRepository.getCurrent()
        _settings.value = cfg
        reloadQueueLocked(cfg, restoreLastWord = true)
        initialized = true
        widgetSyncBridge.requestSync()
    }

    private suspend fun ensureInitLocked() {
        if (!initialized) {
            val loaded = settingsRepository.getCurrent()
            _settings.value = loaded
            reloadQueueLocked(loaded, restoreLastWord = true)
            initialized = true
        }
    }

    private suspend fun reloadQueueLocked(cfg: DisplaySettings, restoreLastWord: Boolean) {
        val pool = repository.loadDictPool(cfg.dictKey)
        currentDictName = pool.dictName
        val effectiveSkipKnown = cfg.skipKnown && cfg.dictKey != VirtualDictKeys.KNOWN
        queueEngine.rebuild(
            orderedIds = pool.orderedIds,
            progressById = pool.progressById,
            order = cfg.playOrder,
            skipKnown = effectiveSkipKnown,
            boostUnknown = cfg.boostUnknown,
        )
        if (restoreLastWord && cfg.lastWordId > 0L) {
            queueEngine.seekTo(cfg.lastWordId)
        }
        val toast = if (queueEngine.fellBackBecauseAllKnown) {
            "本词库已全部掌握，开启新一轮复习"
        } else {
            null
        }
        publishCurrentLocked(cfg.copy(dictKey = pool.dictKey), toast = toast)
    }

    private suspend fun publishCurrentLocked(cfg: DisplaySettings, toast: String?): WordEntry? {
        val currentId = queueEngine.currentId()
        val word = currentId?.let { repository.getWordById(it) }
        val progress = word?.let { repository.getProgress(it.wordLower) }
        val stats = repository.getStatsSummary(rangeDays = 1)
        val (pos, total) = queueEngine.position()

        _snapshot.update { prev ->
            prev.copy(
                currentWord = word,
                currentProgress = progress,
                dictKey = cfg.dictKey,
                dictName = currentDictName,
                queueIndex = pos,
                queueTotal = total,
                todayShown = stats.todayShown,
                dailyGoal = cfg.dailyGoal,
                toastMessage = toast ?: prev.toastMessage,
            )
        }
        return word
    }

    private suspend fun persistLastWordIdLocked(wordId: Long) {
        if (_settings.value.lastWordId == wordId) return
        val updated = settingsRepository.update { it.copy(lastWordId = wordId) }
        _settings.value = updated
    }
}
