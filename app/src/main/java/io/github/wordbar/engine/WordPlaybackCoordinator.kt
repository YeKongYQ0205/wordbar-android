package io.github.wordbar.engine

import io.github.wordbar.data.DictPool
import io.github.wordbar.data.WordRepository
import io.github.wordbar.data.prefs.SettingsRepository
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlaybackSnapshot
import io.github.wordbar.model.StudySessionMode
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

enum class SessionStartResult { STARTED, EMPTY_UNLEARNED, EMPTY_LEARNED }

interface WordPlaybackCoordinator {
    val snapshot: StateFlow<PlaybackSnapshot>
    val settings: StateFlow<DisplaySettings>
    suspend fun ensureInitialized()
    suspend fun updateSettings(transform: (DisplaySettings) -> DisplaySettings): DisplaySettings
    suspend fun switchDict(dictKey: String)
    suspend fun prepareSession(mode: StudySessionMode): SessionStartResult
    suspend fun nextWord(
        recordStudyProgress: Boolean = true,
        allowAutoSpeak: Boolean = true,
        syncWidgetImmediately: Boolean = true,
    ): WordEntry?
    suspend fun prevWord(): WordEntry?
    suspend fun toggleFavorite(wordLower: String): Boolean
    suspend fun addStudySeconds(deltaSeconds: Int)
    suspend fun jumpToWord(word: WordEntry)
    fun setPaused(paused: Boolean)
    fun togglePaused()
    fun setOverlayRunning(running: Boolean)
    fun speakCurrent(accentOverride: Accent? = null)
    fun speakText(text: String, accentOverride: Accent? = null)
    fun clearToast()
    suspend fun resetAllProgress()
    suspend fun refreshAfterExternalDataChange()

    @Deprecated("v1 bridge — remove in Task 2.3/4.3")
    @Suppress("DEPRECATION")
    suspend fun markMastery(wordLower: String, status: MasteryStatus) = Unit

    @Deprecated("v1 bridge — remove in Task 2.3/4.3")
    @Suppress("DEPRECATION")
    suspend fun markMasteryAndNext(expectedWordLower: String, status: MasteryStatus): WordEntry? =
        nextWord(recordStudyProgress = status == MasteryStatus.KNOWN)

    @Deprecated("v1 bridge — remove in Task 2.3/4.3")
    suspend fun undoLastMark(): Boolean = false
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
    private var lastPersistedWordId: Long = -1L

    // Session-local back/forward history stack so prevWord() can revisit newly-learned words without un-learning them.
    private val recentBackStack = ArrayDeque<Long>()
    private val forwardRedoStack = ArrayDeque<Long>()
    private var activeOverrideWordId: Long? = null

    private val _settings = MutableStateFlow(DisplaySettings())
    override val settings: StateFlow<DisplaySettings> = _settings.asStateFlow()

    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    override suspend fun ensureInitialized() = mutex.withLock {
        ensureInitLocked()
    }

    override suspend fun updateSettings(
        transform: (DisplaySettings) -> DisplaySettings,
    ): DisplaySettings = mutex.withLock {
        val old = if (initialized) _settings.value else settingsRepository.getCurrent()
        val updated = settingsRepository.update(transform)
        _settings.value = updated
        if (!initialized) {
            lastPersistedWordId = settingsRepository.getLastWordId()
            reloadQueueLocked(updated, restoreLastWord = true, allowAutoFallback = true, publish = true)
            initialized = true
        } else {
            val dictChanged = updated.dictKey != old.dictKey
            val sessionModeChanged = updated.sessionMode != old.sessionMode
            val playOrderChanged = updated.playOrder != old.playOrder
            when {
                dictChanged -> {
                    clearSessionHistoryLocked()
                    settingsRepository.saveLastWordId(-1L)
                    lastPersistedWordId = -1L
                    reloadQueueLocked(updated, restoreLastWord = false, allowAutoFallback = true, publish = true)
                }
                sessionModeChanged -> {
                    clearSessionHistoryLocked()
                    reloadQueueLocked(updated, restoreLastWord = false, allowAutoFallback = true, publish = true)
                }
                playOrderChanged -> {
                    val curId = currentDisplayWordIdLocked()
                    reloadQueueLocked(updated, restoreLastWord = false, allowAutoFallback = false, publish = false)
                    if (activeOverrideWordId == null && curId != null) {
                        queueEngine.seekTo(curId)
                    }
                    publishCurrentLocked(_settings.value, toast = null, clearPreviousToast = true)
                }
                else -> {
                    @Suppress("DEPRECATION")
                    _snapshot.update { it.copy(dailyGoal = updated.dailyGoal) }
                }
            }
        }
        widgetSyncBridge.requestSync(urgent = true)
        _settings.value
    }

    override suspend fun switchDict(dictKey: String) = mutex.withLock {
        clearSessionHistoryLocked()
        settingsRepository.saveLastWordId(-1L)
        lastPersistedWordId = -1L
        val updated = settingsRepository.update { it.copy(dictKey = dictKey, lastWordId = -1L) }
        _settings.value = updated
        reloadQueueLocked(updated, restoreLastWord = false, allowAutoFallback = true, publish = true)
        initialized = true
        widgetSyncBridge.requestSync(urgent = true)
    }

    override suspend fun prepareSession(mode: StudySessionMode): SessionStartResult = mutex.withLock {
        ensureInitLocked()
        val cfg = _settings.value
        val pool = repository.loadDictPool(cfg.dictKey)
        currentDictName = pool.dictName

        val unlearnedIds = filterPoolIds(pool, learned = false)
        val learnedIds = filterPoolIds(pool, learned = true)

        if (mode == StudySessionMode.LEARN && unlearnedIds.isEmpty()) {
            _snapshot.update { it.copy(toastMessage = "本词书已学完，可点击回顾") }
            return@withLock SessionStartResult.EMPTY_UNLEARNED
        }
        if (mode == StudySessionMode.REVIEW && learnedIds.isEmpty()) {
            _snapshot.update { it.copy(toastMessage = "当前词书暂无已学单词，请先学习") }
            return@withLock SessionStartResult.EMPTY_LEARNED
        }

        clearSessionHistoryLocked()
        val nextCfg = if (cfg.sessionMode != mode || pool.dictKey != cfg.dictKey) {
            settingsRepository.update { it.copy(dictKey = pool.dictKey, sessionMode = mode) }
        } else {
            cfg
        }
        _settings.value = nextCfg

        val targetIds = if (mode == StudySessionMode.LEARN) unlearnedIds else learnedIds
        queueEngine.rebuild(targetIds, nextCfg.playOrder)
        val word = publishCurrentLocked(nextCfg, toast = null, clearPreviousToast = true)
        persistLastWordIdLocked(word?.id ?: -1L)
        widgetSyncBridge.requestSync(urgent = true)
        SessionStartResult.STARTED
    }

    override suspend fun nextWord(
        recordStudyProgress: Boolean,
        allowAutoSpeak: Boolean,
        syncWidgetImmediately: Boolean,
    ): WordEntry? = mutex.withLock {
        ensureInitLocked()
        var cfg = _settings.value
        var toast: String? = null

        if (forwardRedoStack.isNotEmpty()) {
            val curId = currentDisplayWordIdLocked()
            if (curId != null) {
                pushHistory(recentBackStack, curId)
            }
            val nextId = forwardRedoStack.removeLast()
            activeOverrideWordId = if (queueEngine.seekTo(nextId)) null else nextId
        } else {
            val curId = currentDisplayWordIdLocked()
            val curWord = curId?.let { repository.getWordById(it) }

            when (cfg.sessionMode) {
                StudySessionMode.LEARN -> {
                    if (recordStudyProgress && curWord != null) {
                        pushHistory(recentBackStack, curWord.id)
                        repository.markWordLearned(curWord.wordLower)
                        val wrapped = queueEngine.removeAllAndAdvance(curWord.id)
                        activeOverrideWordId = null
                        if (queueEngine.size() == 0) {
                            val (exhaustedCfg, exhaustionToast) = handleLearnQueueExhaustedLocked(cfg)
                            cfg = exhaustedCfg
                            toast = exhaustionToast
                        } else if (wrapped) {
                            reloadQueueLocked(cfg, restoreLastWord = false, allowAutoFallback = true, publish = false)
                            cfg = _settings.value
                        }
                    } else {
                        val (_, wrapped) = queueEngine.nextId()
                        activeOverrideWordId = null
                        if (wrapped) {
                            reloadQueueLocked(cfg, restoreLastWord = false, allowAutoFallback = true, publish = false)
                            cfg = _settings.value
                        }
                        val nextId = queueEngine.currentId()
                        if (curWord != null && nextId != null && nextId != curWord.id) {
                            pushHistory(recentBackStack, curWord.id)
                        }
                    }
                }
                StudySessionMode.REVIEW -> {
                    if (recordStudyProgress && curWord != null) {
                        repository.recordWordReviewed(curWord.wordLower)
                    }
                    val (_, wrapped) = queueEngine.nextId()
                    activeOverrideWordId = null
                    if (wrapped) {
                        reloadQueueLocked(cfg, restoreLastWord = false, allowAutoFallback = false, publish = false)
                        cfg = _settings.value
                    }
                    val nextId = queueEngine.currentId()
                    if (curWord != null && nextId != null && nextId != curWord.id) {
                        pushHistory(recentBackStack, curWord.id)
                    }
                }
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
        if (recentBackStack.isNotEmpty()) {
            val curId = currentDisplayWordIdLocked()
            if (curId != null) {
                pushHistory(forwardRedoStack, curId)
            }
            activeOverrideWordId = recentBackStack.removeLast()
        } else {
            forwardRedoStack.clear()
            activeOverrideWordId = null
            queueEngine.prevId()
        }
        val word = publishCurrentLocked(cfg, toast = null, clearPreviousToast = true)
        persistLastWordIdLocked(word?.id ?: -1L)
        if (word != null && cfg.autoSpeak && !cfg.hidePron) {
            speechEngine.speak(word.word, cfg.accent, cfg.duckAudio, cfg.speechRate)
        }
        widgetSyncBridge.requestSync(urgent = true)
        word
    }

    override suspend fun toggleFavorite(wordLower: String): Boolean = mutex.withLock {
        ensureInitLocked()
        val key = wordLower.trim().lowercase()
        if (key.isEmpty()) return@withLock false
        val isFav = repository.toggleDefaultFavorite(key)
        val cur = _snapshot.value.currentWord
        if (cur != null && cur.wordLower == key) {
            val msg = if (isFav) "已加入生词本 ★" else "已移出生词本"
            @Suppress("DEPRECATION")
            _snapshot.update { prev ->
                val updatedBridgeProgress = prev.currentProgress?.copy(isFavorite = isFav)
                    ?: WordProgress(wordLower = key, isFavorite = isFav)
                prev.copy(
                    isCurrentFavorite = isFav,
                    currentProgress = updatedBridgeProgress,
                    toastMessage = msg,
                )
            }
        }
        widgetSyncBridge.requestSync(urgent = true)
        isFav
    }

    override suspend fun addStudySeconds(deltaSeconds: Int) {
        if (deltaSeconds <= 0) return
        mutex.withLock {
            repository.addStudySeconds(deltaSeconds)
        }
    }

    override suspend fun jumpToWord(word: WordEntry) = mutex.withLock {
        ensureInitLocked()
        val cfg = _settings.value
        @Suppress("DEPRECATION")
        val dictChanged = word.dictKey.isNotBlank() &&
            word.dictKey != cfg.dictKey &&
            !VirtualDictKeys.isVirtual(cfg.dictKey)
        if (dictChanged) {
            clearSessionHistoryLocked()
            settingsRepository.saveLastWordId(-1L)
            lastPersistedWordId = -1L
            val updated = settingsRepository.update { it.copy(dictKey = word.dictKey, lastWordId = -1L) }
            _settings.value = updated
            reloadQueueLocked(updated, restoreLastWord = false, allowAutoFallback = true, publish = false)
        } else {
            val curId = currentDisplayWordIdLocked()
            if (curId != null && curId != word.id) {
                pushHistory(recentBackStack, curId)
            }
            forwardRedoStack.clear()
            activeOverrideWordId = null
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
        clearSessionHistoryLocked()
        repository.resetAllLearningData()
        val cfg = _settings.value
        @Suppress("DEPRECATION")
        val nextCfg = if (VirtualDictKeys.isVirtual(cfg.dictKey)) {
            settingsRepository.update { it.copy(dictKey = "CET4", lastWordId = -1L) }
        } else {
            cfg
        }
        _settings.value = nextCfg
        settingsRepository.saveLastWordId(-1L)
        lastPersistedWordId = -1L
        reloadQueueLocked(nextCfg, restoreLastWord = false, allowAutoFallback = true, publish = true)
        widgetSyncBridge.requestSync(urgent = true)
    }

    override suspend fun refreshAfterExternalDataChange() = mutex.withLock {
        clearSessionHistoryLocked()
        val cfg = settingsRepository.getCurrent()
        _settings.value = cfg
        lastPersistedWordId = settingsRepository.getLastWordId()
        reloadQueueLocked(cfg, restoreLastWord = true, allowAutoFallback = true, publish = true)
        initialized = true
        widgetSyncBridge.requestSync(urgent = true)
    }

    private suspend fun ensureInitLocked() {
        if (!initialized) {
            val loaded = settingsRepository.getCurrent()
            _settings.value = loaded
            lastPersistedWordId = settingsRepository.getLastWordId()
            reloadQueueLocked(loaded, restoreLastWord = true, allowAutoFallback = true, publish = true)
            initialized = true
        }
    }

    private suspend fun reloadQueueLocked(
        cfg: DisplaySettings,
        restoreLastWord: Boolean,
        allowAutoFallback: Boolean,
        publish: Boolean,
    ) {
        val pool = repository.loadDictPool(cfg.dictKey)
        currentDictName = pool.dictName

        val unlearnedIds = filterPoolIds(pool, learned = false)
        val learnedIds = filterPoolIds(pool, learned = true)

        val effectiveMode = if (allowAutoFallback) {
            when {
                cfg.sessionMode == StudySessionMode.REVIEW && learnedIds.isEmpty() && unlearnedIds.isNotEmpty() ->
                    StudySessionMode.LEARN
                cfg.sessionMode == StudySessionMode.LEARN && unlearnedIds.isEmpty() && learnedIds.isNotEmpty() ->
                    StudySessionMode.REVIEW
                else -> cfg.sessionMode
            }
        } else {
            cfg.sessionMode
        }

        val effectiveCfg = if (pool.dictKey != cfg.dictKey || effectiveMode != cfg.sessionMode) {
            settingsRepository.update {
                it.copy(dictKey = pool.dictKey, sessionMode = effectiveMode)
            }
        } else {
            cfg
        }
        _settings.value = effectiveCfg

        val targetIds = when (effectiveCfg.sessionMode) {
            StudySessionMode.LEARN -> unlearnedIds
            StudySessionMode.REVIEW -> learnedIds
        }
        queueEngine.rebuild(targetIds, effectiveCfg.playOrder)

        val restoreTarget = if (lastPersistedWordId > 0L) lastPersistedWordId else effectiveCfg.lastWordId
        if (restoreLastWord && restoreTarget > 0L) {
            queueEngine.seekTo(restoreTarget)
        }
        if (publish) {
            publishCurrentLocked(effectiveCfg, toast = null, clearPreviousToast = true)
        }
    }

    private suspend fun publishCurrentLocked(
        cfg: DisplaySettings,
        toast: String?,
        clearPreviousToast: Boolean = false,
    ): WordEntry? {
        val currentId = currentDisplayWordIdLocked()
        val word = currentId?.let { repository.getWordById(it) }
        val isFav = word?.let { repository.isWordInDefaultVocab(it.wordLower) } ?: false
        @Suppress("DEPRECATION")
        val progress = word?.let { w ->
            repository.getProgress(w.wordLower)?.let {
                if (it.isFavorite != isFav) it.copy(isFavorite = isFav) else it
            } ?: if (isFav) WordProgress(wordLower = w.wordLower, isFavorite = true) else null
        }
        val bookProgress = repository.getActiveBookProgress(cfg.dictKey)
        val todayStat = repository.getTodayDailyStat()
        val (pos, total) = queueEngine.position()

        _snapshot.update { prev ->
            @Suppress("DEPRECATION")
            prev.copy(
                currentWord = word,
                isCurrentFavorite = isFav,
                dictKey = cfg.dictKey,
                dictName = currentDictName,
                sessionMode = cfg.sessionMode,
                queueIndex = pos,
                queueTotal = total,
                activeBookLearnedCount = bookProgress.learnedCount,
                activeBookUnlearnedCount = bookProgress.unlearnedCount,
                activeBookTotalCount = bookProgress.totalCount,
                todayLearned = todayStat?.learnedCount ?: 0,
                todayReviewed = todayStat?.reviewedCount ?: 0,
                toastMessage = if (clearPreviousToast) toast else (toast ?: prev.toastMessage),
                currentProgress = progress,
                todayShown = todayStat?.shownCount ?: 0,
                dailyGoal = cfg.dailyGoal,
                canUndoMark = false,
            )
        }
        return word
    }

    private suspend fun handleLearnQueueExhaustedLocked(cfg: DisplaySettings): Pair<DisplaySettings, String?> {
        val pool = repository.loadDictPool(cfg.dictKey)
        currentDictName = pool.dictName
        val unlearnedIds = filterPoolIds(pool, learned = false)
        val learnedIds = filterPoolIds(pool, learned = true)
        if (unlearnedIds.isNotEmpty()) {
            queueEngine.rebuild(unlearnedIds, cfg.playOrder)
            return cfg to null
        }
        if (learnedIds.isNotEmpty()) {
            val nextCfg = settingsRepository.update {
                it.copy(dictKey = pool.dictKey, sessionMode = StudySessionMode.REVIEW)
            }
            _settings.value = nextCfg
            queueEngine.rebuild(learnedIds, nextCfg.playOrder)
            forwardRedoStack.clear()
            activeOverrideWordId = null
            if (recentBackStack.lastOrNull() == queueEngine.currentId()) {
                recentBackStack.removeLast()
            }
            return nextCfg to "本词书已学完，切换回顾"
        }
        return cfg to null
    }

    private fun currentDisplayWordIdLocked(): Long? = activeOverrideWordId ?: queueEngine.currentId()

    private fun clearSessionHistoryLocked() {
        recentBackStack.clear()
        forwardRedoStack.clear()
        activeOverrideWordId = null
    }

    private fun pushHistory(stack: ArrayDeque<Long>, wordId: Long) {
        if (stack.lastOrNull() == wordId) return
        if (stack.size >= MAX_HISTORY_SIZE) {
            stack.removeFirst()
        }
        stack.addLast(wordId)
    }

    private fun filterPoolIds(pool: DictPool, learned: Boolean): LongArray {
        val filtered = ArrayList<Long>(pool.orderedIds.size)
        for (id in pool.orderedIds) {
            val isWordLearned = pool.progressById[id]?.isLearned == true
            if (isWordLearned == learned) {
                filtered.add(id)
            }
        }
        return filtered.toLongArray()
    }

    private suspend fun persistLastWordIdLocked(wordId: Long) {
        if (lastPersistedWordId == wordId) return
        lastPersistedWordId = wordId
        settingsRepository.saveLastWordId(wordId)
    }

    private companion object {
        const val MAX_HISTORY_SIZE = 50
    }
}
