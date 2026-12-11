package io.github.wordbar.engine

import io.github.wordbar.data.DictPool
import io.github.wordbar.data.RestoreMode
import io.github.wordbar.data.WordRepository
import io.github.wordbar.data.prefs.SettingsRepository
import io.github.wordbar.model.Accent
import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.DictMeta
import io.github.wordbar.model.DisplaySettings
import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlayOrder
import io.github.wordbar.model.StatsCalculator
import io.github.wordbar.model.StatsSummary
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class WordPlaybackCoordinatorTest {

    @Test
    fun markMasteryAndToggleFavoriteStayIndependent() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)

        val favOn = fixture.coordinator.toggleFavorite("alpha")
        assertTrue(favOn)
        assertTrue(fixture.coordinator.snapshot.value.currentProgress?.isFavorite == true)

        fixture.coordinator.markMastery("alpha", MasteryStatus.KNOWN)
        val afterKnown = fixture.repo.getProgress("alpha")!!
        assertEquals(MasteryStatus.KNOWN, afterKnown.mastery)
        assertTrue("Marking KNOWN must NOT overwrite favorite flag", afterKnown.isFavorite)

        val favOff = fixture.coordinator.toggleFavorite("alpha")
        assertFalse(favOff)
        val afterUnfav = fixture.repo.getProgress("alpha")!!
        assertEquals(MasteryStatus.KNOWN, afterUnfav.mastery)
        assertFalse(afterUnfav.isFavorite)
    }

    @Test
    fun nextWordCountsShownSpeaksWhenAutoSpeakEnabledAndRebuildsAfterWrap() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(
                dictKey = "CET4",
                playOrder = PlayOrder.SEQ,
                skipKnown = true,
                autoSpeak = true,
                hidePron = false,
            ),
        )
        fixture.coordinator.ensureInitialized()
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)

        // Mark alpha KNOWN so it gets skipped on the next round wrap
        fixture.coordinator.markMastery("alpha", MasteryStatus.KNOWN)

        fixture.coordinator.nextWord(countAsShown = true) // beta
        assertEquals("beta", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(1, fixture.coordinator.snapshot.value.todayShown)
        assertEquals(listOf("beta"), fixture.speech.spokenWords)

        fixture.coordinator.nextWord(countAsShown = true) // gamma
        assertEquals("gamma", fixture.coordinator.snapshot.value.currentWord?.word)

        fixture.coordinator.nextWord(countAsShown = true) // wraps around -> rebuild skips alpha -> lands on beta!
        assertEquals("beta", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(2, fixture.coordinator.snapshot.value.queueTotal)
        assertTrue(fixture.widgetSync.syncCount >= 3)
    }

    @Test
    fun hidePronSuppressesAutoSpeakAndManualSpeak() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(
                dictKey = "CET4",
                playOrder = PlayOrder.SEQ,
                autoSpeak = true,
                hidePron = true,
            ),
        )
        fixture.coordinator.ensureInitialized()
        fixture.coordinator.nextWord()
        fixture.coordinator.speakCurrent()
        assertTrue(fixture.speech.spokenWords.isEmpty())
    }

    @Test
    fun resetAllProgressClearsStatsAndRebuildsFullPool() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(dictKey = "CET4", playOrder = PlayOrder.SEQ, skipKnown = true),
        )
        fixture.coordinator.ensureInitialized()
        fixture.coordinator.markMastery("alpha", MasteryStatus.KNOWN)
        fixture.coordinator.nextWord()
        assertTrue(fixture.coordinator.snapshot.value.todayShown > 0)

        fixture.coordinator.resetAllProgress()
        assertEquals(0, fixture.coordinator.snapshot.value.todayShown)
        assertEquals(3, fixture.coordinator.snapshot.value.queueTotal)
        assertTrue(fixture.repo.getAllProgress().isEmpty())
    }

    @Test
    fun concurrentMarkMasteryAndNextMarksAndAdvancesOnlyOnce() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(dictKey = "CET4", playOrder = PlayOrder.SEQ),
        )
        fixture.coordinator.ensureInitialized()
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)

        val jobs = listOf(
            async { fixture.coordinator.markMasteryAndNext("alpha", MasteryStatus.KNOWN) },
            async { fixture.coordinator.markMasteryAndNext("alpha", MasteryStatus.KNOWN) },
        )
        jobs.awaitAll()

        // Must advance only ONCE (alpha -> beta), NOT double-skip to gamma, and mark alpha only once
        assertEquals("beta", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(1, fixture.repo.getProgress("alpha")?.seenCount)
        assertEquals(1, fixture.coordinator.snapshot.value.todayShown)
    }

    @Test
    fun speakCurrentFlashesGuidanceToastWhenEnglishTtsMissing() = runTest {
        val fixture = createFixture(ttsAvailability = TtsAvailability.MISSING_ENGLISH_VOICE)
        fixture.coordinator.ensureInitialized()
        fixture.coordinator.speakCurrent()

        assertTrue(fixture.speech.spokenWords.isEmpty())
        assertTrue(
            fixture.coordinator.snapshot.value.toastMessage?.contains("语音") == true,
        )
    }

    @Test
    fun nextWordUsesLightweightTodayShownInsteadOfFullStatsSummary() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()
        fixture.repo.fullStatsCalls = 0
        fixture.coordinator.nextWord(countAsShown = true)
        assertEquals("nextWord must use O(1) getTodayShown instead of full getStatsSummary", 0, fixture.repo.fullStatsCalls)
    }

    @Test
    fun nextWordWithAllowAutoSpeakFalseNeverSpeaksEvenWhenAutoSpeakEnabled() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(
                dictKey = "CET4",
                playOrder = PlayOrder.SEQ,
                autoSpeak = true,
                hidePron = false,
            ),
        )
        fixture.coordinator.ensureInitialized()
        fixture.coordinator.nextWord(countAsShown = false, allowAutoSpeak = false)
        assertEquals("beta", fixture.coordinator.snapshot.value.currentWord?.word)
        assertTrue("Background refresh must never speak out loud", fixture.speech.spokenWords.isEmpty())
    }

    @Test
    fun markMasteryAndNextRemovesKnownFromQueueAndSupportsUndo() = runTest {
        val fixture = createFixture(
            initialSettings = DisplaySettings(dictKey = "CET4", playOrder = PlayOrder.SEQ, skipKnown = true),
        )
        fixture.coordinator.ensureInitialized()
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(3, fixture.coordinator.snapshot.value.queueTotal)

        fixture.coordinator.markMasteryAndNext("alpha", MasteryStatus.KNOWN)
        assertEquals("beta", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(2, fixture.coordinator.snapshot.value.queueTotal)
        assertTrue(fixture.coordinator.snapshot.value.canUndoMark)

        val undone = fixture.coordinator.undoLastMark()
        assertTrue(undone)
        assertEquals("alpha", fixture.coordinator.snapshot.value.currentWord?.word)
        assertEquals(null, fixture.repo.getProgress("alpha"))
        assertFalse(fixture.coordinator.snapshot.value.canUndoMark)
    }

    @Test
    fun persistLastWordIdDoesNotTriggerFullSettingsUpdate() = runTest {
        val fixture = createFixture()
        fixture.coordinator.ensureInitialized()
        fixture.settings.updateCalls = 0
        fixture.coordinator.nextWord(countAsShown = true)
        assertEquals(0, fixture.settings.updateCalls)
        assertEquals(2L, fixture.settings.savedCursorId)
    }

    private data class Fixture(
        val repo: FakeWordRepository,
        val settings: FakeSettingsRepository,
        val speech: FakeSpeechEngine,
        val widgetSync: FakeWidgetSync,
        val coordinator: DefaultWordPlaybackCoordinator,
    )

    private fun createFixture(
        initialSettings: DisplaySettings = DisplaySettings(dictKey = "CET4", playOrder = PlayOrder.SEQ),
        ttsAvailability: TtsAvailability = TtsAvailability.READY,
    ): Fixture {
        val words = listOf(
            WordEntry(1L, "CET4", "alpha", "alpha", "ˈælfə", "ˈælfə", listOf(TransItem("n", "阿尔法")), emptyList(), emptyList()),
            WordEntry(2L, "CET4", "beta", "beta", "ˈbeɪtə", "ˈbiːtə", listOf(TransItem("n", "贝塔")), emptyList(), emptyList()),
            WordEntry(3L, "CET4", "gamma", "gamma", "ˈɡæmə", "ˈɡæmə", listOf(TransItem("n", "伽马")), emptyList(), emptyList()),
        )
        val repo = FakeWordRepository(words)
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

    private class FakeWordRepository(private val words: List<WordEntry>) : WordRepository {
        var fullStatsCalls = 0
        private val progressMap = MutableStateFlow<Map<String, WordProgress>>(emptyMap())
        private val dailyMap = MutableStateFlow<Map<String, DailyStat>>(emptyMap())

        override suspend fun getAllDicts(): List<DictMeta> =
            listOf(DictMeta("CET4", "大学英语四级", words.size, progressMap.value.values.count { it.mastery == MasteryStatus.KNOWN }))

        override suspend fun loadDictPool(dictKey: String): DictPool {
            val ids = words.map { it.id }.toLongArray()
            val pById = words.mapNotNull { w -> progressMap.value[w.wordLower]?.let { w.id to it } }.toMap()
            return DictPool(dictKey, "大学英语四级", ids, pById)
        }

        override suspend fun getWordById(id: Long): WordEntry? = words.find { it.id == id }
        override suspend fun searchWords(query: String, dictKey: String?, limit: Int): List<WordEntry> =
            words.filter { it.wordLower.contains(query.lowercase()) }.take(limit)

        override suspend fun getProgress(wordLower: String): WordProgress? = progressMap.value[wordLower.lowercase()]
        override suspend fun getAllProgress(): List<WordProgress> = progressMap.value.values.toList()

        override suspend fun markMastery(wordLower: String, status: MasteryStatus, nowMillis: Long): WordProgress {
            val k = wordLower.lowercase()
            val cur = progressMap.value[k] ?: WordProgress(k)
            val upd = cur.copy(mastery = status, seenCount = cur.seenCount + 1, lastUpdatedMillis = nowMillis)
            progressMap.value = progressMap.value + (k to upd)
            return upd
        }

        override suspend fun toggleFavorite(wordLower: String, nowMillis: Long): WordProgress {
            val k = wordLower.lowercase()
            val cur = progressMap.value[k] ?: WordProgress(k)
            val upd = cur.copy(isFavorite = !cur.isFavorite, seenCount = cur.seenCount + 1, lastUpdatedMillis = nowMillis)
            progressMap.value = progressMap.value + (k to upd)
            return upd
        }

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
        override suspend fun getTodayShown(dateKey: String): Int = dailyMap.value[dateKey]?.shownCount ?: 0
        override suspend fun restoreWordProgress(wordLower: String, previous: WordProgress?) {
            val k = wordLower.lowercase()
            progressMap.value = if (previous == null) {
                progressMap.value - k
            } else {
                progressMap.value + (k to previous)
            }
        }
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
