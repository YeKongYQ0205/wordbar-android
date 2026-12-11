package io.github.wordbar.engine

import io.github.wordbar.data.DictPool
import io.github.wordbar.data.RestoreMode
import io.github.wordbar.data.WordRepository
import io.github.wordbar.data.prefs.SettingsRepository
import io.github.wordbar.model.Accent
import io.github.wordbar.model.ActiveBookProgress
import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.DictMeta
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlayOrder
import io.github.wordbar.model.StatsCalculator
import io.github.wordbar.model.StatsSummary
import io.github.wordbar.model.StudySessionMode
import io.github.wordbar.model.TransItem
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordProgress
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class WordPlaybackCoordinatorTest {

    @Test
    fun prepareSessionLearnLoadsOnlyUnlearnedAndReturnsEmptyUnlearnedWhenCompleted() = runTest {
        val fixture = createFixture()
        fixture.repo.markWordLearned("alpha", dateKey = "2026-12-01")
        fixture.coordinator.ensureInitialized()

        val result = fixture.coordinator.prepareSession(StudySessionMode.LEARN)
        assertEquals(SessionStartResult.STARTED, result)
        val snap = fixture.coordinator.snapshot.value
        assertEquals(StudySessionMode.LEARN, snap.sessionMode)
        assertEquals(2, snap.queueTotal)
        assertEquals(1, snap.activeBookLearnedCount)
        assertEquals(2, snap.activeBookUnlearnedCount)
        assertEquals(3, snap.activeBookTotalCount)
        assertEquals("beta", snap.currentWord?.word)

        fixture.coordinator.nextWord(recordStudyProgress = false)
        assertEquals("gamma", fixture.coordinator.snapshot.value.currentWord?.word)
        fixture.coordinator.nextWord(recordStudyProgress = false)
        assertEquals("beta", fixture.coordinator.snapshot.value.currentWord?.word)

        // Complete remaining unlearned words in repo, then try prepareSession(LEARN)
        fixture.repo.markWordLearned("beta", dateKey = "2026-12-01")
        fixture.repo.markWordLearned("gamma", dateKey = "2026-12-01")
        val emptyResult = fixture.coordinator.prepareSession(StudySessionMode.LEARN)
        assertEquals(SessionStartResult.EMPTY_UNLEARNED, emptyResult)
    }

    @Test
    fun prepareSessionReviewLoadsOnlyLearnedAndReturnsEmptyLearnedWhenZeroLearned() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()

        val emptyReview = fixture.coordinator.prepareSession(StudySessionMode.REVIEW)
        assertEquals(SessionStartResult.EMPTY_LEARNED, emptyReview)
        assertEquals(StudySessionMode.LEARN, fixture.coordinator.snapshot.value.sessionMode)
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)

        fixture.repo.markWordLearned("alpha", dateKey = "2026-12-01")
        fixture.repo.markWordLearned("gamma", dateKey = "2026-12-02")

        val started = fixture.coordinator.prepareSession(StudySessionMode.REVIEW)
        assertEquals(SessionStartResult.STARTED, started)
        val snap = fixture.coordinator.snapshot.value
        assertEquals(StudySessionMode.REVIEW, snap.sessionMode)
        assertEquals(2, snap.queueTotal)
        assertEquals("alpha", snap.currentWord?.word)

        fixture.coordinator.nextWord(recordStudyProgress = false)
        assertEquals("gamma", fixture.coordinator.snapshot.value.currentWord?.word)
        fixture.coordinator.nextWord(recordStudyProgress = false)
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)
    }

    @Test
    fun learnModeNextWordMarksLearnedRemovesFromQueueAndUpdatesCounts() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(
                dictKey = "CET4",
                playOrder = PlayOrder.SEQ,
                sessionMode = StudySessionMode.LEARN,
                autoSpeak = true,
                hidePron = false,
            ),
        )
        fixture.coordinator.ensureInitialized()
        val today = StatsCalculator.formatDate(LocalDate.now())

        val next = fixture.coordinator.nextWord(recordStudyProgress = true)
        assertEquals("beta", next?.word)

        val alphaProgress = fixture.repo.getProgress("alpha")
        assertNotNull(alphaProgress)
        assertEquals(today, alphaProgress?.learnedDate)
        assertTrue(alphaProgress?.isLearned == true)

        val snap = fixture.coordinator.snapshot.value
        assertEquals("beta", snap.currentWord?.word)
        assertEquals(2, snap.queueTotal)
        assertEquals(1, snap.activeBookLearnedCount)
        assertEquals(2, snap.activeBookUnlearnedCount)
        assertEquals(1, snap.todayLearned)
        assertEquals(listOf("beta"), fixture.speech.spokenWords)

        // recordStudyProgress = false must not mark beta as learned
        fixture.coordinator.nextWord(recordStudyProgress = false)
        assertNull(fixture.repo.getProgress("beta"))
        assertEquals(1, fixture.coordinator.snapshot.value.todayLearned)
        assertEquals(2, fixture.coordinator.snapshot.value.queueTotal)
    }

    @Test
    fun learnModeFinishingLastUnlearnedWordAutoSwitchesToReviewWithToast() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(
                dictKey = "CET4",
                playOrder = PlayOrder.SEQ,
                sessionMode = StudySessionMode.LEARN,
            ),
        )
        fixture.coordinator.ensureInitialized()

        fixture.coordinator.nextWord(recordStudyProgress = true) // learns alpha -> beta
        fixture.coordinator.nextWord(recordStudyProgress = true) // learns beta -> gamma
        assertEquals(1, fixture.coordinator.snapshot.value.queueTotal)
        assertEquals("gamma", fixture.coordinator.snapshot.value.currentWord?.word)

        val switchedWord = fixture.coordinator.nextWord(recordStudyProgress = true) // learns gamma -> exhausts LEARN
        assertNotNull(switchedWord)

        val snap = fixture.coordinator.snapshot.value
        assertEquals(StudySessionMode.REVIEW, snap.sessionMode)
        assertEquals(StudySessionMode.REVIEW, fixture.settings.getCurrent().sessionMode)
        assertEquals(3, snap.queueTotal)
        assertEquals("本词书已学完，切换回顾", snap.toastMessage)
        assertEquals(3, snap.activeBookLearnedCount)
        assertEquals(0, snap.activeBookUnlearnedCount)
        assertEquals(3, snap.todayLearned)
    }

    @Test
    fun prevWordUsesSessionBackStackWithoutUnlearningAndForwardRedoDoesNotDoubleCount() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(
                dictKey = "CET4",
                playOrder = PlayOrder.SEQ,
                sessionMode = StudySessionMode.LEARN,
            ),
        )
        fixture.coordinator.ensureInitialized()
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)

        fixture.coordinator.nextWord(recordStudyProgress = true) // learns alpha -> beta
        fixture.coordinator.nextWord(recordStudyProgress = true) // learns beta -> gamma
        assertEquals("gamma", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(2, fixture.coordinator.snapshot.value.todayLearned)
        assertEquals(2, fixture.coordinator.snapshot.value.activeBookLearnedCount)

        // Step back twice into recently-learned words without un-learning them
        val back1 = fixture.coordinator.prevWord()
        assertEquals("beta", back1?.word)
        assertTrue(fixture.repo.getProgress("beta")?.isLearned == true)
        assertEquals(2, fixture.coordinator.snapshot.value.todayLearned)
        assertEquals(2, fixture.coordinator.snapshot.value.activeBookLearnedCount)

        val back2 = fixture.coordinator.prevWord()
        assertEquals("alpha", back2?.word)
        assertTrue(fixture.repo.getProgress("alpha")?.isLearned == true)
        assertEquals(2, fixture.coordinator.snapshot.value.todayLearned)

        // Toggling favorite while viewing back-stack word updates current state without altering progress
        assertTrue(fixture.coordinator.toggleFavorite("alpha"))
        assertTrue(fixture.coordinator.snapshot.value.isCurrentFavorite)
        assertEquals(2, fixture.coordinator.snapshot.value.todayLearned)
        assertEquals(2, fixture.coordinator.snapshot.value.activeBookLearnedCount)

        // Step forward twice via forwardRedoStack without double-counting todayLearned or learnedCount
        val fwd1 = fixture.coordinator.nextWord(recordStudyProgress = true)
        assertEquals("beta", fwd1?.word)
        assertFalse(fixture.coordinator.snapshot.value.isCurrentFavorite)
        assertEquals(2, fixture.coordinator.snapshot.value.todayLearned)
        assertEquals(2, fixture.coordinator.snapshot.value.activeBookLearnedCount)

        val fwd2 = fixture.coordinator.nextWord(recordStudyProgress = true)
        assertEquals("gamma", fwd2?.word)
        assertNull(fixture.repo.getProgress("gamma"))
        assertEquals(2, fixture.coordinator.snapshot.value.todayLearned)
        assertEquals(2, fixture.coordinator.snapshot.value.activeBookLearnedCount)

        // Now forwardRedoStack is drained: advancing from gamma learns gamma and exhausts LEARN -> REVIEW
        fixture.coordinator.nextWord(recordStudyProgress = true)
        assertEquals(StudySessionMode.REVIEW, fixture.coordinator.snapshot.value.sessionMode)
        assertEquals(3, fixture.coordinator.snapshot.value.todayLearned)
        assertEquals(3, fixture.coordinator.snapshot.value.activeBookLearnedCount)
        assertEquals("本词书已学完，切换回顾", fixture.coordinator.snapshot.value.toastMessage)
    }

    @Test
    fun learnExhaustionWaitsUntilForwardRedoStackIsDrained() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(
                dictKey = "CET4",
                playOrder = PlayOrder.SEQ,
                sessionMode = StudySessionMode.LEARN,
            ),
        )
        fixture.coordinator.ensureInitialized()

        fixture.coordinator.nextWord(recordStudyProgress = true) // learns alpha -> beta
        fixture.coordinator.nextWord(recordStudyProgress = true) // learns beta -> gamma (last unlearned)
        assertEquals("gamma", fixture.coordinator.snapshot.value.currentWord?.word)

        // Step back to beta -> forwardRedoStack = [gamma]
        fixture.coordinator.prevWord()
        assertEquals("beta", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(StudySessionMode.LEARN, fixture.coordinator.snapshot.value.sessionMode)

        // Stepping forward moves back to gamma without prematurely exhausting LEARN
        val redo = fixture.coordinator.nextWord(recordStudyProgress = true)
        assertEquals("gamma", redo?.word)
        assertEquals(StudySessionMode.LEARN, fixture.coordinator.snapshot.value.sessionMode)
        assertNull(fixture.repo.getProgress("gamma"))

        // Now advancing learns gamma and triggers exhaustion -> REVIEW
        fixture.coordinator.nextWord(recordStudyProgress = true)
        assertEquals(StudySessionMode.REVIEW, fixture.coordinator.snapshot.value.sessionMode)
        assertEquals(3, fixture.coordinator.snapshot.value.todayLearned)
    }

    @Test
    fun reviewModeNextWordIncrementsTodayReviewedWithoutChangingOriginalLearnedDate() = runTest {
        val fixture = createFixture()
        fixture.repo.markWordLearned("alpha", dateKey = "2026-01-15", nowMillis = 1000L)
        fixture.repo.markWordLearned("beta", dateKey = "2026-01-16", nowMillis = 2000L)
        fixture.coordinator.ensureInitialized()

        assertEquals(SessionStartResult.STARTED, fixture.coordinator.prepareSession(StudySessionMode.REVIEW))
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)

        val next = fixture.coordinator.nextWord(recordStudyProgress = true)
        assertEquals("beta", next?.word)

        val snap = fixture.coordinator.snapshot.value
        assertEquals(1, snap.todayReviewed)
        assertEquals(0, snap.todayLearned)
        val alphaProg = fixture.repo.getProgress("alpha")!!
        assertEquals("2026-01-15", alphaProg.learnedDate)
        assertEquals(1000L, alphaProg.learnedMillis)
        assertEquals(2, alphaProg.seenCount)
        assertTrue(alphaProg.lastReviewedMillis > 0L)
    }

    @Test
    fun prevWordWhenBackStackIsEmptyWrapsQueueBackwardWithoutMarkingLearned() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(
                dictKey = "CET4",
                playOrder = PlayOrder.SEQ,
                sessionMode = StudySessionMode.LEARN,
            ),
        )
        fixture.coordinator.ensureInitialized()
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)

        val wrappedBack = fixture.coordinator.prevWord()
        assertEquals("gamma", wrappedBack?.word)
        assertEquals("gamma", fixture.coordinator.snapshot.value.currentWord?.word)
        assertNull(fixture.repo.getProgress("gamma"))
        assertEquals(0, fixture.coordinator.snapshot.value.todayLearned)
        assertEquals(0, fixture.coordinator.snapshot.value.activeBookLearnedCount)
    }

    @Test
    fun switchDictAndResetAllProgressAutoFallbackBetweenLearnAndReview() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(
                dictKey = "CET4",
                playOrder = PlayOrder.SEQ,
                sessionMode = StudySessionMode.LEARN,
            ),
        )
        // CET6 is 100% learned; GRE has 0 learned words
        fixture.repo.markWordLearned("delta", dateKey = "2026-12-01")
        fixture.repo.markWordLearned("epsilon", dateKey = "2026-12-01")
        fixture.coordinator.ensureInitialized()

        // LEARN -> REVIEW when switching to a 100% learned book
        fixture.coordinator.switchDict("CET6")
        assertEquals("CET6", fixture.coordinator.snapshot.value.dictKey)
        assertEquals(StudySessionMode.REVIEW, fixture.coordinator.snapshot.value.sessionMode)
        assertEquals(StudySessionMode.REVIEW, fixture.settings.getCurrent().sessionMode)
        assertEquals("delta", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(2, fixture.coordinator.snapshot.value.queueTotal)

        // REVIEW -> LEARN when switching to a book with 0 learned words
        fixture.coordinator.switchDict("GRE")
        assertEquals("GRE", fixture.coordinator.snapshot.value.dictKey)
        assertEquals(StudySessionMode.LEARN, fixture.coordinator.snapshot.value.sessionMode)
        assertEquals(StudySessionMode.LEARN, fixture.settings.getCurrent().sessionMode)
        assertEquals("zeta", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(2, fixture.coordinator.snapshot.value.queueTotal)

        // REVIEW -> LEARN on resetAllProgress
        fixture.coordinator.switchDict("CET6")
        assertEquals(StudySessionMode.REVIEW, fixture.coordinator.snapshot.value.sessionMode)
        fixture.coordinator.resetAllProgress()
        val afterReset = fixture.coordinator.snapshot.value
        assertEquals(StudySessionMode.LEARN, afterReset.sessionMode)
        assertEquals(StudySessionMode.LEARN, fixture.settings.getCurrent().sessionMode)
        assertEquals("delta", afterReset.currentWord?.word)
        assertEquals(2, afterReset.queueTotal)
        assertEquals(0, afterReset.activeBookLearnedCount)
        assertEquals(0, afterReset.todayLearned)
        assertTrue(fixture.repo.getAllProgress().isEmpty())
    }

    @Test
    fun toggleFavoriteUpdatesDefaultVocabWithoutModifyingLearnedCounts() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)
        assertFalse(fixture.coordinator.snapshot.value.isCurrentFavorite)

        val favOn = fixture.coordinator.toggleFavorite("alpha")
        assertTrue(favOn)
        assertTrue(fixture.coordinator.snapshot.value.isCurrentFavorite)
        assertTrue(fixture.repo.isWordInDefaultVocab("alpha"))
        assertEquals("已加入生词本 ★", fixture.coordinator.snapshot.value.toastMessage)
        assertEquals(0, fixture.coordinator.snapshot.value.activeBookLearnedCount)
        assertEquals(0, fixture.coordinator.snapshot.value.todayLearned)
        assertNull(fixture.repo.getProgress("alpha"))

        val favOff = fixture.coordinator.toggleFavorite("alpha")
        assertFalse(favOff)
        assertFalse(fixture.coordinator.snapshot.value.isCurrentFavorite)
        assertFalse(fixture.repo.isWordInDefaultVocab("alpha"))
        assertEquals("已移出生词本", fixture.coordinator.snapshot.value.toastMessage)
        assertEquals(0, fixture.coordinator.snapshot.value.activeBookLearnedCount)
        assertEquals(0, fixture.coordinator.snapshot.value.todayLearned)
    }

    @Test
    fun addStudySecondsPersistsPositiveDeltasAndIgnoresNonPositive() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()

        fixture.coordinator.addStudySeconds(0)
        fixture.coordinator.addStudySeconds(-15)
        assertEquals(0, fixture.repo.getTodayDailyStat()?.studySeconds ?: 0)

        fixture.coordinator.addStudySeconds(30)
        assertEquals(30, fixture.repo.getTodayDailyStat()?.studySeconds)

        fixture.coordinator.addStudySeconds(15)
        assertEquals(45, fixture.repo.getTodayDailyStat()?.studySeconds)
    }

    @Test
    fun nextWordUsesLightweightTodayDailyStatInsteadOfFullStatsSummary() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()
        fixture.repo.fullStatsCalls = 0
        fixture.coordinator.nextWord(recordStudyProgress = true)
        assertEquals(
            "nextWord must use lightweight getTodayDailyStat instead of full getStatsSummary",
            0,
            fixture.repo.fullStatsCalls,
        )
    }

    @Test
    fun concurrentNextWordCallsAreSerializedAndAdvanceCleanlyOnceEach() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()

        val results = listOf(
            async { fixture.coordinator.nextWord(recordStudyProgress = true) },
            async { fixture.coordinator.nextWord(recordStudyProgress = true) },
        ).awaitAll()

        assertEquals(listOf("beta", "gamma"), results.map { it?.word })
        assertEquals("gamma", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(2, fixture.coordinator.snapshot.value.todayLearned)
        assertEquals(2, fixture.coordinator.snapshot.value.activeBookLearnedCount)
        assertTrue(fixture.repo.getProgress("alpha")?.isLearned == true)
        assertTrue(fixture.repo.getProgress("beta")?.isLearned == true)
        assertNull(fixture.repo.getProgress("gamma"))
    }

    @Test
    fun hidePronAndAllowAutoSpeakFalseSuppressSpeechAndMissingTtsShowsToast() = runTest {
        val hiddenPron = createFixture(
            initialSettings = DisplaySettings(dictKey = "CET4", playOrder = PlayOrder.SEQ, autoSpeak = true, hidePron = true),
        )
        hiddenPron.coordinator.ensureInitialized()
        hiddenPron.coordinator.nextWord(recordStudyProgress = true)
        hiddenPron.coordinator.speakCurrent()
        assertTrue(hiddenPron.speech.spokenWords.isEmpty())

        val silentAdvance = createFixture(
            initialSettings = DisplaySettings(dictKey = "CET4", playOrder = PlayOrder.SEQ, autoSpeak = true, hidePron = false),
        )
        silentAdvance.coordinator.ensureInitialized()
        silentAdvance.coordinator.nextWord(recordStudyProgress = false, allowAutoSpeak = false)
        assertEquals("beta", silentAdvance.coordinator.snapshot.value.currentWord?.word)
        assertTrue(silentAdvance.speech.spokenWords.isEmpty())

        val missingVoice = createFixture(ttsAvailability = TtsAvailability.MISSING_ENGLISH_VOICE)
        missingVoice.coordinator.ensureInitialized()
        missingVoice.coordinator.speakCurrent()
        assertTrue(missingVoice.speech.spokenWords.isEmpty())
        assertTrue(missingVoice.coordinator.snapshot.value.toastMessage?.contains("语音") == true)
    }

    @Test
    fun persistLastWordIdDoesNotTriggerFullSettingsUpdate() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()
        fixture.settings.updateCalls = 0
        fixture.coordinator.nextWord(recordStudyProgress = true)
        assertEquals(0, fixture.settings.updateCalls)
        assertEquals(2L, fixture.settings.savedCursorId)
    }

    @Test
    fun emptyBookAndJumpToWordClearForwardRedoSafely() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()
        fixture.coordinator.nextWord(recordStudyProgress = true) // learns alpha -> beta
        fixture.coordinator.prevWord() // back to alpha, forwardRedo = [beta]

        val gamma = fixture.repo.getWordById(3L)!!
        fixture.coordinator.jumpToWord(gamma)
        assertEquals("gamma", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals("已定位到 gamma", fixture.coordinator.snapshot.value.toastMessage)

        // forwardRedo was cleared by jumpToWord, so nextWord advances normally from gamma (learns gamma -> beta)
        fixture.coordinator.nextWord(recordStudyProgress = true)
        assertTrue(fixture.repo.getProgress("gamma")?.isLearned == true)
        assertEquals("beta", fixture.coordinator.snapshot.value.currentWord?.word)

        // Switching to empty book produces safe empty snapshot without crashing
        fixture.coordinator.switchDict("EMPTY")
        val emptySnap = fixture.coordinator.snapshot.value
        assertNull(emptySnap.currentWord)
        assertEquals(0, emptySnap.queueTotal)
        assertEquals(0, emptySnap.activeBookTotalCount)
        assertNull(fixture.coordinator.nextWord(recordStudyProgress = true))
        assertNull(fixture.coordinator.prevWord())
        assertEquals(SessionStartResult.EMPTY_UNLEARNED, fixture.coordinator.prepareSession(StudySessionMode.LEARN))
        assertEquals(SessionStartResult.EMPTY_LEARNED, fixture.coordinator.prepareSession(StudySessionMode.REVIEW))
    }

    private data class Fixture(
        val repo: FakeWordRepository,
        val settings: FakeSettingsRepository,
        val speech: FakeSpeechEngine,
        val widgetSync: FakeWidgetSync,
        val coordinator: DefaultWordPlaybackCoordinator,
    )

    private fun createFixture(
        initialSettings: DisplaySettings = DisplaySettings(
            dictKey = "CET4",
            playOrder = PlayOrder.SEQ,
            sessionMode = StudySessionMode.LEARN,
        ),
        ttsAvailability: TtsAvailability = TtsAvailability.READY,
    ): Fixture {
        val words = listOf(
            WordEntry(1L, "CET4", "alpha", "alpha", "ˈælfə", "ˈælfə", listOf(TransItem("n", "阿尔法")), emptyList(), emptyList()),
            WordEntry(2L, "CET4", "beta", "beta", "ˈbeɪtə", "ˈbiːtə", listOf(TransItem("n", "贝塔")), emptyList(), emptyList()),
            WordEntry(3L, "CET4", "gamma", "gamma", "ˈɡæmə", "ˈɡæmə", listOf(TransItem("n", "伽马")), emptyList(), emptyList()),
            WordEntry(4L, "CET6", "delta", "delta", "ˈdeltə", "ˈdeltə", listOf(TransItem("n", "德尔塔")), emptyList(), emptyList()),
            WordEntry(5L, "CET6", "epsilon", "epsilon", "ˈepsɪlɒn", "ˈepsɪlɒn", listOf(TransItem("n", "艾普西隆")), emptyList(), emptyList()),
            WordEntry(6L, "GRE", "zeta", "zeta", "ˈzeɪtə", "ˈziːtə", listOf(TransItem("n", "泽塔")), emptyList(), emptyList()),
            WordEntry(7L, "GRE", "eta", "eta", "ˈeɪtə", "ˈiːtə", listOf(TransItem("n", "伊塔")), emptyList(), emptyList()),
        )
        val bookNames = mapOf(
            "CET4" to "大学英语四级",
            "CET6" to "大学英语六级",
            "GRE" to "GRE词汇",
            "EMPTY" to "空词书",
        )
        val repo = FakeWordRepository(words, bookNames)
        val settings = FakeSettingsRepository(initialSettings)
        val speech = FakeSpeechEngine(ttsAvailability)
        val widgetSync = FakeWidgetSync()
        val coordinator = DefaultWordPlaybackCoordinator(
            repository = repo,
            settingsRepository = settings,
            queueEngine = StudyQueueEngine(Random(42)),
            speechEngine = speech,
            widgetSyncBridge = widgetSync,
        )
        return Fixture(repo, settings, speech, widgetSync, coordinator)
    }

    private class FakeSettingsRepository(initial: DisplaySettings) : SettingsRepository {
        private val state = MutableStateFlow(initial.clamped())
        var updateCalls = 0
        var savedCursorId = initial.lastWordId
        override val settings: Flow<DisplaySettings> = state
        override suspend fun getCurrent(): DisplaySettings = state.value
        override suspend fun getLastWordId(): Long = savedCursorId
        override suspend fun saveLastWordId(wordId: Long) {
            savedCursorId = wordId
        }
        override suspend fun update(transform: (DisplaySettings) -> DisplaySettings): DisplaySettings {
            updateCalls++
            val next = transform(state.value).clamped()
            state.value = next
            return next
        }
    }

    private class FakeSpeechEngine(
        initialAvailability: TtsAvailability = TtsAvailability.READY,
    ) : SpeechEngine {
        val spokenWords = mutableListOf<String>()
        override val availability: StateFlow<TtsAvailability> = MutableStateFlow(initialAvailability)
        override fun speak(text: String, accent: Accent, duckAudio: Boolean, speechRate: Float) {
            if (availability.value == TtsAvailability.READY) {
                spokenWords.add(text)
            }
        }
        override fun stop() {}
        override fun release() {}
    }

    private class FakeWidgetSync : WidgetSyncBridge {
        var syncCount = 0
        var urgentCount = 0
        override fun requestSync(urgent: Boolean) {
            syncCount++
            if (urgent) urgentCount++
        }
    }

    private class FakeWordRepository(
        private val words: List<WordEntry>,
        private val bookNames: Map<String, String>,
    ) : WordRepository {
        var fullStatsCalls = 0
        private val progressMap = MutableStateFlow<Map<String, WordProgress>>(emptyMap())
        private val dailyMap = MutableStateFlow<Map<String, DailyStat>>(emptyMap())
        private val defaultVocabSet = MutableStateFlow<Set<String>>(emptySet())

        override suspend fun getAllDicts(): List<DictMeta> =
            bookNames.map { (key, name) ->
                val bookWords = words.filter { it.dictKey == key }
                val learned = bookWords.count { progressMap.value[it.wordLower]?.isLearned == true }
                DictMeta(key, name, bookWords.size, learned)
            }

        override suspend fun loadDictPool(dictKey: String): DictPool {
            val resolvedKey = if (bookNames.containsKey(dictKey)) dictKey else bookNames.keys.first()
            val bookWords = words.filter { it.dictKey == resolvedKey }
            val ids = bookWords.map { it.id }.toLongArray()
            val pById = bookWords.mapNotNull { w ->
                val prog = progressMap.value[w.wordLower]
                val isFav = w.wordLower in defaultVocabSet.value
                when {
                    prog != null -> w.id to prog.copy(isFavorite = isFav)
                    isFav -> w.id to WordProgress(wordLower = w.wordLower, isFavorite = true)
                    else -> null
                }
            }.toMap()
            return DictPool(resolvedKey, bookNames[resolvedKey] ?: resolvedKey, ids, pById)
        }

        override suspend fun getActiveBookProgress(dictKey: String): ActiveBookProgress {
            val resolvedKey = if (bookNames.containsKey(dictKey)) dictKey else bookNames.keys.first()
            val bookWords = words.filter { it.dictKey == resolvedKey }
            val learned = bookWords.count { progressMap.value[it.wordLower]?.isLearned == true }
            return ActiveBookProgress(
                dictKey = resolvedKey,
                dictName = bookNames[resolvedKey] ?: resolvedKey,
                totalCount = bookWords.size,
                learnedCount = learned,
            )
        }

        override suspend fun getWordById(id: Long): WordEntry? = words.find { it.id == id }
        override suspend fun searchWords(query: String, dictKey: String?, limit: Int): List<WordEntry> =
            words.filter { it.wordLower.contains(query.lowercase()) }.take(limit)

        override suspend fun getProgress(wordLower: String): WordProgress? =
            progressMap.value[wordLower.lowercase()]?.let {
                it.copy(isFavorite = wordLower.lowercase() in defaultVocabSet.value)
            }

        override suspend fun getAllProgress(): List<WordProgress> =
            progressMap.value.values.map { it.copy(isFavorite = it.wordLower in defaultVocabSet.value) }

        override suspend fun markWordLearned(
            wordLower: String,
            dateKey: String,
            nowMillis: Long,
        ): WordProgress {
            val key = wordLower.trim().lowercase()
            val existing = progressMap.value[key]
            if (existing != null && existing.isLearned) {
                return existing.copy(isFavorite = key in defaultVocabSet.value)
            }
            val updated = WordProgress(
                wordLower = key,
                learnedDate = dateKey,
                learnedMillis = nowMillis,
                lastReviewedMillis = existing?.lastReviewedMillis ?: 0L,
                seenCount = (existing?.seenCount ?: 0) + 1,
                isFavorite = key in defaultVocabSet.value,
            )
            progressMap.value = progressMap.value + (key to updated)
            val stat = dailyMap.value[dateKey] ?: DailyStat(dateKey)
            dailyMap.value = dailyMap.value + (
                dateKey to stat.copy(
                    learnedCount = stat.learnedCount + 1,
                    shownCount = stat.shownCount + 1,
                )
            )
            return updated
        }

        override suspend fun recordWordReviewed(
            wordLower: String,
            dateKey: String,
            nowMillis: Long,
        ): WordProgress {
            val key = wordLower.trim().lowercase()
            val existing = progressMap.value[key]
            val updated = WordProgress(
                wordLower = key,
                learnedDate = existing?.learnedDate,
                learnedMillis = existing?.learnedMillis ?: 0L,
                lastReviewedMillis = nowMillis,
                seenCount = (existing?.seenCount ?: 0) + 1,
                isFavorite = key in defaultVocabSet.value,
            )
            progressMap.value = progressMap.value + (key to updated)
            val stat = dailyMap.value[dateKey] ?: DailyStat(dateKey)
            dailyMap.value = dailyMap.value + (
                dateKey to stat.copy(
                    reviewedCount = stat.reviewedCount + 1,
                    shownCount = stat.shownCount + 1,
                )
            )
            return updated
        }

        override suspend fun addStudySeconds(deltaSeconds: Int, dateKey: String) {
            if (deltaSeconds <= 0) return
            val stat = dailyMap.value[dateKey] ?: DailyStat(dateKey)
            dailyMap.value = dailyMap.value + (dateKey to stat.copy(studySeconds = stat.studySeconds + deltaSeconds))
        }

        override suspend fun isWordInDefaultVocab(wordLower: String): Boolean =
            wordLower.trim().lowercase() in defaultVocabSet.value

        override suspend fun toggleDefaultFavorite(wordLower: String, nowMillis: Long): Boolean {
            val key = wordLower.trim().lowercase()
            val nowFav = key !in defaultVocabSet.value
            defaultVocabSet.value = if (nowFav) {
                defaultVocabSet.value + key
            } else {
                defaultVocabSet.value - key
            }
            return nowFav
        }

        override suspend fun getTodayDailyStat(dateKey: String): DailyStat? = dailyMap.value[dateKey]

        @Deprecated("v1 bridge — remove in Task 4.3")
        @Suppress("DEPRECATION")
        override suspend fun markMastery(wordLower: String, status: MasteryStatus, nowMillis: Long): WordProgress {
            val k = wordLower.lowercase()
            val cur = progressMap.value[k] ?: WordProgress(k)
            val upd = cur.copy(mastery = status, seenCount = cur.seenCount + 1, lastUpdatedMillis = nowMillis)
            progressMap.value = progressMap.value + (k to upd)
            return upd
        }

        @Deprecated("v1 bridge — remove in Task 4.3")
        @Suppress("DEPRECATION")
        override suspend fun toggleFavorite(wordLower: String, nowMillis: Long): WordProgress {
            val k = wordLower.lowercase()
            val nowFav = toggleDefaultFavorite(k, nowMillis)
            return progressMap.value[k]?.copy(isFavorite = nowFav) ?: WordProgress(k, isFavorite = nowFav)
        }

        @Deprecated("v1 bridge — remove in Task 4.3")
        override suspend fun incrementShown(dateKey: String, delta: Int) {
            val cur = dailyMap.value[dateKey] ?: DailyStat(dateKey)
            dailyMap.value = dailyMap.value + (dateKey to cur.copy(shownCount = cur.shownCount + delta))
        }

        override suspend fun getStatsSummary(rangeDays: Int, today: LocalDate): StatsSummary {
            fullStatsCalls++
            return StatsCalculator.buildSummary(dailyMap.value.values.toList(), progressMap.value.values.toList(), today, rangeDays)
        }

        override fun observeStatsSummary(rangeDays: Int): Flow<StatsSummary> =
            dailyMap.map { StatsCalculator.buildSummary(it.values.toList(), progressMap.value.values.toList(), LocalDate.now(), rangeDays) }

        override suspend fun getAllDailyStats(): List<DailyStat> = dailyMap.value.values.toList()

        override suspend fun restoreLearningData(
            progress: List<WordProgress>,
            dailyStats: List<DailyStat>,
            mode: RestoreMode,
        ) {
            progressMap.value = progress.associateBy { it.wordLower }
            dailyMap.value = dailyStats.associateBy { it.dateKey }
        }

        override suspend fun resetAllLearningData() {
            progressMap.value = emptyMap()
            dailyMap.value = emptyMap()
        }

        override suspend fun saveCustomBook(dictKey: String, name: String, words: List<WordEntry>) {}
        override suspend fun deleteCustomBook(dictKey: String) {}
    }
}
