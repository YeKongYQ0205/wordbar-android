package io.github.wordbar.engine

import io.github.wordbar.data.WordRepository
import io.github.wordbar.data.prefs.SettingsRepository
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlaybackSnapshot
import io.github.wordbar.model.VirtualDictKeys
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface WidgetSyncBridge {
    fun requestSync(urgent: Boolean = true)
}

object NoOpWidgetSyncBridge : WidgetSyncBridge {
    override fun requestSync(urgent: Boolean) = Unit
}

interface WordPlaybackCoordinator {
    val snapshot: StateFlow<PlaybackSnapshot>
    val settings: StateFlow<DisplaySettings>
    suspend fun ensureInitialized()
    suspend fun updateSettings(transform: (DisplaySettings) -> DisplaySettings): DisplaySettings
    suspend fun switchDict(dictKey: String)
    suspend fun nextWord(
        countAsShown: Boolean = true,
        allowAutoSpeak: Boolean = true,
        syncWidgetImmediately: Boolean = true,
    ): WordEntry?
    suspend fun prevWord(): WordEntry?
    suspend fun markMastery(wordLower: String, status: MasteryStatus)
    suspend fun markMasteryAndNext(expectedWordLower: String, status: MasteryStatus): WordEntry?
    suspend fun undoLastMark(): Boolean
    suspend fun toggleFavorite(wordLower: String): Boolean
    suspend fun jumpToWord(word: WordEntry)
    fun setPaused(paused: Boolean)
    fun togglePaused()
    fun setOverlayRunning(running: Boolean)
    fun speakCurrent(accentOverride: Accent? = null)
    fun speakText(text: String, accentOverride: Accent? = null)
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

    private data class UndoRecord(
        val wordId: Long,
        val wordLower: String,
        val previousProgress: WordProgress?,
        val dictKey: String,
    )

    private val mutex = Mutex()
    private var initialized = false
    private var currentDictName: String = "大学英语四级"
    private var lastPersistedWordId: Long = -1L
    private var lastUndo: UndoRecord? = null

    private val _settings = MutableStateFlow(DisplaySettings())
    override val settings: StateFlow<DisplaySettings> = _settings.asStateFlow()

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    override suspend fun ensureInitialized() = mutex.withLock {
        if (initialized) return
        val loaded = settingsRepository.getCurrent()
        _settings.value = loaded
        lastPersistedWordId = settingsRepository.getLastWordId()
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
            lastPersistedWordId = settingsRepository.getLastWordId()
            reloadQueueLocked(updated, restoreLastWord = true)
            initialized = true
        } else {
            val dictChanged = updated.dictKey != old.dictKey
            val queueRuleChanged = updated.playOrder != old.playOrder ||
                updated.skipKnown != old.skipKnown ||
                updated.boostUnknown != old.boostUnknown
            if (dictChanged) {
                lastUndo = null
                reloadQueueLocked(updated, restoreLastWord = false)
            } else if (queueRuleChanged) {
                val curId = queueEngine.currentId()
                reloadQueueLocked(updated, restoreLastWord = false, publish = false)
                if (curId != null) queueEngine.seekTo(curId)
                publishCurrentLocked(updated, toast = null, clearPreviousToast = true)
            } else {
                _snapshot.update { it.copy(dailyGoal = updated.dailyGoal) }
            }
        }
        widgetSyncBridge.requestSync(urgent = true)
        updated
    }

    override suspend fun switchDict(dictKey: String) {
        settingsRepository.saveLastWordId(-1L)
        lastPersistedWordId = -1L
        updateSettings { it.copy(dictKey = dictKey, lastWordId = -1L) }
    }

    override suspend fun nextWord(
        countAsShown: Boolean,
        allowAutoSpeak: Boolean,
        syncWidgetImmediately: Boolean,
    ): WordEntry? = mutex.withLock {
        ensureInitLocked()
        val cfg = _settings.value
        val (_, wrapped) = queueEngine.nextId()
        if (countAsShown && queueEngine.currentId() != null) {
            repository.incrementShown(delta = 1)
        }
        var toast: String? = null
        if (wrapped) {
            reloadQueueLocked(cfg, restoreLastWord = false, publish = false)
            if (queueEngine.fellBackBecauseAllKnown) {
                toast = "本词库已全部掌握，开启新一轮复习"
            }
        }
        val word = publishCurrentLocked(cfg, toast = toast, clearPreviousToast = true)
        persistLastWordIdLocked(word?.id ?: -1L)
        if (allowAutoSpeak && word != null && cfg.autoSpeak && !cfg.hidePron) {
            speechEngine.speak(word.word, cfg.accent, cfg.duckAudio, cfg.speechRate)
        }
        widgetSyncBridge.requestSync(urgent = syncWidgetImmediately)
        word
    }

    override suspend fun prevWord(): WordEntry? = mutex.withLock {
        ensureInitLocked()
        val cfg = _settings.value
        queueEngine.prevId()
        val word = publishCurrentLocked(cfg, toast = null, clearPreviousToast = true)
        persistLastWordIdLocked(word?.id ?: -1L)
        if (word != null && cfg.autoSpeak && !cfg.hidePron) {
            speechEngine.speak(word.word, cfg.accent, cfg.duckAudio, cfg.speechRate)
        }
        widgetSyncBridge.requestSync(urgent = true)
        word
    }

    override suspend fun markMastery(wordLower: String, status: MasteryStatus) = mutex.withLock {
        ensureInitLocked()
        markMasteryLocked(wordLower, status)
        widgetSyncBridge.requestSync(urgent = true)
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

        val effectiveSkipKnown = cfg.skipKnown && cfg.dictKey != VirtualDictKeys.KNOWN
        val shouldRemoveFromActiveQueue = (status == MasteryStatus.KNOWN && effectiveSkipKnown) ||
            (cfg.dictKey == VirtualDictKeys.UNKNOWN && status != MasteryStatus.UNKNOWN) ||
            (cfg.dictKey == VirtualDictKeys.DUE_REVIEW)

        val wrapped = if (shouldRemoveFromActiveQueue) {
            queueEngine.removeAllAndAdvance(cur.id)
        } else {
            queueEngine.nextId().second
        }

        if (queueEngine.currentId() != null) {
            repository.incrementShown(delta = 1)
        }

        var toast: String? = msg
        if (wrapped || queueEngine.size() == 0) {
            reloadQueueLocked(cfg, restoreLastWord = false, publish = false)
            if (queueEngine.fellBackBecauseAllKnown) {
                toast = "本词库已全部掌握，开启新一轮复习"
            }
        }
        val next = publishCurrentLocked(cfg, toast = toast, clearPreviousToast = true)
        persistLastWordIdLocked(next?.id ?: -1L)
        if (next != null && cfg.autoSpeak && !cfg.hidePron) {
            speechEngine.speak(next.word, cfg.accent, cfg.duckAudio, cfg.speechRate)
        }
        widgetSyncBridge.requestSync(urgent = true)
        next
    }

    override suspend fun undoLastMark(): Boolean = mutex.withLock {
        ensureInitLocked()
        val record = lastUndo ?: return@withLock false
        lastUndo = null
        repository.restoreWordProgress(record.wordLower, record.previousProgress)
        val cfg = _settings.value
        if (cfg.dictKey == record.dictKey) {
            queueEngine.focusWord(record.wordId)
        }
        val word = publishCurrentLocked(cfg, toast = "已撤回上次标记", clearPreviousToast = true)
        persistLastWordIdLocked(word?.id ?: -1L)
        widgetSyncBridge.requestSync(urgent = true)
        true
    }

    private suspend fun markMasteryLocked(wordLower: String, status: MasteryStatus): String {
        val cfg = _settings.value
        val cur = _snapshot.value.currentWord
        val normalized = wordLower.trim().lowercase()
        val previous = repository.getProgress(normalized)
        val updated = repository.markMastery(normalized, status)

        if (cur != null && cur.wordLower == updated.wordLower) {
            lastUndo = UndoRecord(
                wordId = cur.id,
                wordLower = updated.wordLower,
                previousProgress = previous,
                dictKey = cfg.dictKey,
            )
            if (status == MasteryStatus.UNKNOWN && cfg.boostUnknown) {
                queueEngine.enqueueSoon(cur.id)
            } else if (status == MasteryStatus.KNOWN && cfg.skipKnown && cfg.dictKey != VirtualDictKeys.KNOWN) {
                queueEngine.removeUpcoming(cur.id)
            }
        }

        val msg = when (status) {
            MasteryStatus.KNOWN -> "已标记为认识 ✓"
            MasteryStatus.UNKNOWN -> "已标记为不熟悉 ✗"
            MasteryStatus.NEW -> "已重置为未学"
        }
        if (cur != null && cur.wordLower == updated.wordLower) {
            _snapshot.update {
                it.copy(
                    currentProgress = updated,
                    canUndoMark = lastUndo != null,
                    toastMessage = msg,
                )
            }
        }
        return msg
    }

    override suspend fun toggleFavorite(wordLower: String): Boolean = mutex.withLock {
        ensureInitLocked()
        val updated = repository.toggleFavorite(wordLower)
        val cur = _snapshot.value.currentWord
        if (cur != null && cur.wordLower == updated.wordLower) {
            if (!updated.isFavorite && _settings.value.dictKey == VirtualDictKeys.FAVORITES) {
                queueEngine.removeUpcoming(cur.id)
            }
            val msg = if (updated.isFavorite) "已加入收藏 ★" else "已取消收藏"
            _snapshot.update { it.copy(currentProgress = updated, toastMessage = msg) }
        }
        widgetSyncBridge.requestSync(urgent = true)
        updated.isFavorite
    }

    override suspend fun jumpToWord(word: WordEntry) = mutex.withLock {
        ensureInitLocked()
        val cfg = _settings.value
        if (word.dictKey.isNotBlank() && word.dictKey != cfg.dictKey && !VirtualDictKeys.isVirtual(cfg.dictKey)) {
            val updated = settingsRepository.update { it.copy(dictKey = word.dictKey) }
            _settings.value = updated
            reloadQueueLocked(updated, restoreLastWord = false, publish = false)
        }
        queueEngine.focusWord(word.id)
        val activeCfg = _settings.value
        publishCurrentLocked(activeCfg, toast = "已定位到 ${word.word}", clearPreviousToast = true)
        persistLastWordIdLocked(word.id)
        widgetSyncBridge.requestSync(urgent = true)
    }

    override fun setPaused(paused: Boolean) {
        if (paused) speechEngine.stop()
        _snapshot.update { it.copy(isPaused = paused) }
        widgetSyncBridge.requestSync(urgent = true)
    }

    override fun togglePaused() {
        setPaused(!_snapshot.value.isPaused)
    }

    override fun setOverlayRunning(running: Boolean) {
        _snapshot.update { it.copy(isOverlayRunning = running) }
    }

    override fun speakCurrent(accentOverride: Accent?) {
        val word = _snapshot.value.currentWord?.word ?: return
        speakText(word, accentOverride)
    }

    override fun speakText(text: String, accentOverride: Accent?) {
        val cfg = _settings.value
        if (cfg.hidePron) return
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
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
        speechEngine.speak(cleaned, accentOverride ?: cfg.accent, cfg.duckAudio, cfg.speechRate)
    }

    override fun clearToast() {
        _snapshot.update { it.copy(toastMessage = null) }
    }

    override suspend fun resetAllProgress() = mutex.withLock {
        ensureInitLocked()
        lastUndo = null
        repository.resetAllLearningData()
        val cfg = _settings.value
        val nextCfg = if (VirtualDictKeys.isVirtual(cfg.dictKey)) {
            settingsRepository.update { it.copy(dictKey = "CET4", lastWordId = -1L) }
        } else {
            cfg
        }
        _settings.value = nextCfg
        settingsRepository.saveLastWordId(-1L)
        lastPersistedWordId = -1L
        reloadQueueLocked(nextCfg, restoreLastWord = false)
        widgetSyncBridge.requestSync(urgent = true)
    }

    override suspend fun refreshAfterExternalDataChange() = mutex.withLock {
        lastUndo = null
        val cfg = settingsRepository.getCurrent()
        _settings.value = cfg
        lastPersistedWordId = settingsRepository.getLastWordId()
        reloadQueueLocked(cfg, restoreLastWord = true)
        initialized = true
        widgetSyncBridge.requestSync(urgent = true)
    }

    private suspend fun ensureInitLocked() {
        if (!initialized) {
            val loaded = settingsRepository.getCurrent()
            _settings.value = loaded
            lastPersistedWordId = settingsRepository.getLastWordId()
            reloadQueueLocked(loaded, restoreLastWord = true)
            initialized = true
        }
    }

    private suspend fun reloadQueueLocked(
        cfg: DisplaySettings,
        restoreLastWord: Boolean,
        publish: Boolean = true,
    ) {
        val pool = repository.loadDictPool(cfg.dictKey)
        currentDictName = pool.dictName
        if (pool.dictKey != cfg.dictKey) {
            _settings.value = cfg.copy(dictKey = pool.dictKey)
        }
        val effectiveSkipKnown = cfg.skipKnown &&
            pool.dictKey != VirtualDictKeys.KNOWN &&
            pool.dictKey != VirtualDictKeys.DUE_REVIEW
        queueEngine.rebuild(
            orderedIds = pool.orderedIds,
            progressById = pool.progressById,
            order = cfg.playOrder,
            skipKnown = effectiveSkipKnown,
            boostUnknown = cfg.boostUnknown,
        )
        val restoreTarget = if (lastPersistedWordId > 0L) lastPersistedWordId else cfg.lastWordId
        if (restoreLastWord && restoreTarget > 0L) {
            queueEngine.seekTo(restoreTarget)
        }
        if (publish) {
            val toast = if (queueEngine.fellBackBecauseAllKnown) {
                "本词库已全部掌握，开启新一轮复习"
            } else {
                null
            }
            publishCurrentLocked(cfg.copy(dictKey = pool.dictKey), toast = toast, clearPreviousToast = true)
        }
    }

    private suspend fun publishCurrentLocked(
        cfg: DisplaySettings,
        toast: String?,
        clearPreviousToast: Boolean = false,
    ): WordEntry? {
        val currentId = queueEngine.currentId()
        val word = currentId?.let { repository.getWordById(it) }
        val progress = word?.let { repository.getProgress(it.wordLower) }
        val todayShown = repository.getTodayShown()
        val (pos, total) = queueEngine.position()

        _snapshot.update { prev ->
            prev.copy(
                currentWord = word,
                currentProgress = progress,
                dictKey = cfg.dictKey,
                dictName = currentDictName,
                queueIndex = pos,
                queueTotal = total,
                todayShown = todayShown,
                dailyGoal = cfg.dailyGoal,
                canUndoMark = lastUndo != null,
                toastMessage = if (clearPreviousToast) toast else (toast ?: prev.toastMessage),
            )
        }
        return word
    }

    private suspend fun persistLastWordIdLocked(wordId: Long) {
        if (lastPersistedWordId == wordId) return
        lastPersistedWordId = wordId
        settingsRepository.saveLastWordId(wordId)
    }
}
