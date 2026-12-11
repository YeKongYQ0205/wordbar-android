package io.github.wordbar.data

import io.github.wordbar.data.catalog.CatalogWordEntity
import io.github.wordbar.data.catalog.DictBookEntity
import io.github.wordbar.model.DateWordCount
import io.github.wordbar.model.StatsSummary
import io.github.wordbar.model.TransItem
import io.github.wordbar.model.WordEntry
import io.github.wordbar.model.WordProgress
import io.github.wordbar.model.WordbookIds
import io.github.wordbar.model.WordbookMeta
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordbookAndHistoryTest {

    @Test
    fun toggleDefaultFavoriteDoesNotSetLearnedDateOrIncrementLearnedStats() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())

        val added = repo.toggleDefaultFavorite("inspect", nowMillis = 1000L)
        assertTrue(added)
        assertTrue(repo.isWordInDefaultVocab("inspect"))
        assertNull(repo.getProgress("inspect"))
        assertTrue(repo.getAllProgress().isEmpty())
        assertTrue(repo.getAllDailyStats().isEmpty())
        assertTrue(repo.getLearnedDateCounts().isEmpty())
        assertTrue(repo.getLearnedWordsByDates(setOf("2026-12-11")).isEmpty())
        assertEquals(listOf("inspect"), repo.getWordsInWordbook(WordbookIds.DEFAULT_VOCAB).map { it.wordLower })

        val removed = repo.toggleDefaultFavorite("inspect", nowMillis = 2000L)
        assertFalse(removed)
        assertFalse(repo.isWordInDefaultVocab("inspect"))
        assertTrue(repo.getWordsInWordbook(WordbookIds.DEFAULT_VOCAB).isEmpty())
        assertTrue(repo.getAllDailyStats().isEmpty())
    }

    @Test
    fun markWordLearnedIsIdempotentAndReviewPreservesLearnedDate() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())

        val first = repo.markWordLearned("inspect", dateKey = "2026-12-10", nowMillis = 1000L)
        assertEquals("2026-12-10", first.learnedDate)
        assertEquals(1000L, first.learnedMillis)
        assertEquals(1, first.seenCount)

        val day1AfterFirst = repo.getAllDailyStats().associateBy { it.dateKey }["2026-12-10"]
        assertEquals(1, day1AfterFirst?.learnedCount)
        assertEquals(1, day1AfterFirst?.shownCount)
        assertEquals(0, day1AfterFirst?.reviewedCount)

        // Calling markWordLearned again on a later date must preserve original learnedDate/millis and NOT double-count
        val second = repo.markWordLearned("inspect", dateKey = "2026-12-11", nowMillis = 5000L)
        assertEquals("2026-12-10", second.learnedDate)
        assertEquals(1000L, second.learnedMillis)
        assertEquals(1, second.seenCount)

        val statsAfterRepeat = repo.getAllDailyStats().associateBy { it.dateKey }
        assertEquals(1, statsAfterRepeat["2026-12-10"]?.learnedCount)
        assertNull(statsAfterRepeat["2026-12-11"])

        // Reviewing on a later date updates lastReviewedMillis, seenCount, and reviewedCount without touching learnedDate
        val reviewed = repo.recordWordReviewed("inspect", dateKey = "2026-12-11", nowMillis = 9000L)
        assertEquals("2026-12-10", reviewed.learnedDate)
        assertEquals(1000L, reviewed.learnedMillis)
        assertEquals(9000L, reviewed.lastReviewedMillis)
        assertEquals(2, reviewed.seenCount)

        val statsAfterReview = repo.getAllDailyStats().associateBy { it.dateKey }
        assertEquals(1, statsAfterReview["2026-12-10"]?.learnedCount)
        assertEquals(0, statsAfterReview["2026-12-11"]?.learnedCount)
        assertEquals(1, statsAfterReview["2026-12-11"]?.reviewedCount)
        assertEquals(1, statsAfterReview["2026-12-11"]?.shownCount)

        // Reviewing an unlearned word keeps learnedDate null
        val unlearnedReview = repo.recordWordReviewed("vivid", dateKey = "2026-12-11", nowMillis = 9500L)
        assertNull(unlearnedReview.learnedDate)
        assertEquals(0L, unlearnedReview.learnedMillis)
        assertEquals(9500L, unlearnedReview.lastReviewedMillis)
        assertEquals(1, unlearnedReview.seenCount)
    }

    @Test
    fun defaultWordbookProtectedAndCustomWordbookCrudAndCascadeWork() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())

        val initialBooks = repo.getAllWordbooks()
        assertEquals(1, initialBooks.size)
        assertEquals(WordbookIds.DEFAULT_VOCAB, initialBooks[0].id)
        assertEquals(WordbookIds.DEFAULT_VOCAB_NAME, initialBooks[0].name)
        assertTrue(initialBooks[0].isDefault)

        assertTrue(runCatching { repo.deleteWordbook(WordbookIds.DEFAULT_VOCAB) }.isFailure)
        assertTrue(runCatching { repo.renameWordbook(WordbookIds.DEFAULT_VOCAB, "重命名") }.isFailure)
        assertTrue(runCatching { repo.createWordbook("   ") }.isFailure)
        assertTrue(runCatching { repo.createWordbook(WordbookIds.DEFAULT_VOCAB_NAME) }.isFailure)

        val bookA = repo.createWordbook("高频错词", nowMillis = 100L)
        val bookB = repo.createWordbook("听力词汇", nowMillis = 200L)
        assertTrue(runCatching { repo.createWordbook("  高频错词 ") }.isFailure)
        assertTrue(runCatching { repo.renameWordbook(bookA.id, "") }.isFailure)
        assertTrue(runCatching { repo.renameWordbook(bookA.id, "听力词汇") }.isFailure)

        repo.renameWordbook(bookA.id, "核心高难词")
        val afterRename = repo.observeWordbooks().first()
        assertEquals(listOf(WordbookIds.DEFAULT_VOCAB, bookA.id, bookB.id), afterRename.map { it.id })
        assertEquals(listOf("生词本", "核心高难词", "听力词汇"), afterRename.map { it.name })

        repo.setWordbooksForWord("inspect", setOf(WordbookIds.DEFAULT_VOCAB, bookA.id, bookB.id), nowMillis = 300L)
        repo.addWordToWordbook(bookA.id, "vivid", nowMillis = 400L)
        assertEquals(setOf(WordbookIds.DEFAULT_VOCAB, bookA.id, bookB.id), repo.getWordbookIdsForWord("inspect"))
        assertEquals(setOf("inspect", "vivid"), repo.getWordsInWordbook(bookA.id).map { it.wordLower }.toSet())

        // Delete bookA -> only bookA entries are removed; default_vocab and bookB remain intact
        repo.deleteWordbook(bookA.id)
        assertEquals(listOf(WordbookIds.DEFAULT_VOCAB, bookB.id), repo.getAllWordbooks().map { it.id })
        assertEquals(setOf(WordbookIds.DEFAULT_VOCAB, bookB.id), repo.getWordbookIdsForWord("inspect"))
        assertTrue(repo.isWordInDefaultVocab("inspect"))
        assertEquals(listOf("inspect"), repo.getWordsInWordbook(bookB.id).map { it.wordLower })
    }

    @Test
    fun resetAllLearningDataClearsProgressStatsHistoryAndPreservesWordbooksAndCustomBooks() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())
        val inspect = repo.getWordByLower("inspect")!!

        repo.markWordLearned("inspect", dateKey = "2026-12-10", nowMillis = 1000L)
        repo.addStudySeconds(180, dateKey = "2026-12-10")
        repo.recordSearchHistory(inspect, nowMillis = 2000L)
        repo.toggleDefaultFavorite("vivid", nowMillis = 3000L)
        val customWb = repo.createWordbook("考研阅读", nowMillis = 4000L)
        repo.addWordToWordbook(customWb.id, "inspect", nowMillis = 4500L)
        repo.saveCustomBook(
            dictKey = "custom_mine",
            name = "我的词库",
            words = listOf(
                WordEntry(
                    id = 0L,
                    dictKey = "custom_mine",
                    word = "serene",
                    wordLower = "serene",
                    usPhonetic = "",
                    ukPhonetic = "",
                    trans = listOf(TransItem("adj", "平静的")),
                    sentences = emptyList(),
                    exams = emptyList(),
                ),
            ),
        )

        repo.resetAllLearningData()

        assertTrue(repo.getAllProgress().isEmpty())
        assertTrue(repo.getAllDailyStats().isEmpty())
        assertTrue(repo.observeSearchHistory().first().isEmpty())

        assertEquals(listOf(WordbookIds.DEFAULT_VOCAB, customWb.id), repo.getAllWordbooks().map { it.id })
        assertTrue(repo.isWordInDefaultVocab("vivid"))
        assertEquals(listOf("inspect"), repo.getWordsInWordbook(customWb.id).map { it.wordLower })
        assertTrue(repo.getAllDicts().any { it.key == "custom_mine" })
    }

    @Test
    fun searchHistoryOrdersMostRecentDeduplicatesCapsAt50AndClears() = runTest {
        val words = (1..55).map { idx ->
            CatalogWordEntity(
                id = idx.toLong(),
                dictKey = "CET4",
                seqIndex = idx,
                word = "Word$idx",
                wordLower = "word$idx",
                usPhonetic = "",
                ukPhonetic = "",
                transJson = """[{"pos":"n","tran":"释义$idx"}]""",
                sentsJson = "[]",
                examsJson = "[]",
            )
        }
        val repo = RoomWordRepository(
            InMemoryCatalogDao(
                books = listOf(DictBookEntity("CET4", "大学英语四级", 55, 0)),
                words = words,
            ),
            InMemoryUserDao(),
        )

        for (i in 1..55) {
            val entry = repo.getWordByLower("word$i")!!
            repo.recordSearchHistory(entry, nowMillis = i * 1000L)
        }

        val capped = repo.observeSearchHistory().first()
        assertEquals(50, capped.size)
        assertEquals("word55", capped.first().first.wordLower)
        assertEquals("word6", capped.last().first.wordLower)
        assertFalse(capped.any { it.first.wordLower == "word1" })

        // Re-searching an existing entry promotes it to top without duplicating
        val repeat = repo.getWordByLower("word10")!!
        repo.recordSearchHistory(repeat, nowMillis = 99_000L)
        val promoted = repo.observeSearchHistory().first()
        assertEquals(50, promoted.size)
        assertEquals("word10", promoted.first().first.wordLower)
        assertEquals(1, promoted.count { it.first.wordLower == "word10" })
        assertNotNull(promoted.first().second)

        repo.clearSearchHistory()
        assertTrue(repo.observeSearchHistory().first().isEmpty())
    }

    @Test
    fun getActiveBookWordsAlphabeticalSortsBuiltInAndCustomBooksCaseInsensitively() = runTest {
        val catalogWords = listOf(
            CatalogWordEntity(1L, "CET4", 0, "Zebra", "zebra", "", "", """[{"pos":"n","tran":"斑马"}]""", "[]", "[]"),
            CatalogWordEntity(2L, "CET4", 1, "alpha", "alpha", "", "", """[{"pos":"n","tran":"阿尔法"}]""", "[]", "[]"),
            CatalogWordEntity(3L, "CET4", 2, "Beta", "beta", "", "", """[{"pos":"n","tran":"贝塔"}]""", "[]", "[]"),
            CatalogWordEntity(4L, "CET4", 3, "aardvark", "aardvark", "", "", """[{"pos":"n","tran":"土豚"}]""", "[]", "[]"),
        )
        val repo = RoomWordRepository(
            InMemoryCatalogDao(listOf(DictBookEntity("CET4", "四级", 4, 0)), catalogWords),
            InMemoryUserDao(),
        )

        val builtInAlpha = repo.getActiveBookWordsAlphabetical("CET4")
        assertEquals(listOf("aardvark", "alpha", "beta", "zebra"), builtInAlpha.map { it.wordLower })

        repo.saveCustomBook(
            dictKey = "custom_alpha",
            name = "自定义",
            words = listOf(
                WordEntry(0L, "custom_alpha", "Delta", "delta", "", "", listOf(TransItem("n", "德尔塔")), emptyList(), emptyList()),
                WordEntry(0L, "custom_alpha", "apple", "apple", "", "", listOf(TransItem("n", "苹果")), emptyList(), emptyList()),
                WordEntry(0L, "custom_alpha", "Charlie", "charlie", "", "", listOf(TransItem("n", "查理")), emptyList(), emptyList()),
            ),
        )
        val customAlpha = repo.getActiveBookWordsAlphabetical("custom_alpha")
        assertEquals(listOf("apple", "charlie", "delta"), customAlpha.map { it.wordLower })
    }

    @Test
    fun learnedDateCountsAndWordsFilterOrphanedCustomWordsConsistently() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())
        repo.saveCustomBook(
            dictKey = "custom_temp",
            name = "临时词库",
            words = listOf(
                WordEntry(0L, "custom_temp", "zephyr", "zephyr", "", "", listOf(TransItem("n", "微风")), emptyList(), emptyList()),
                WordEntry(0L, "custom_temp", "quasar", "quasar", "", "", listOf(TransItem("n", "类星体")), emptyList(), emptyList()),
            ),
        )

        repo.markWordLearned("inspect", dateKey = "2026-12-10", nowMillis = 1000L)
        repo.markWordLearned("zephyr", dateKey = "2026-12-10", nowMillis = 2000L)
        repo.markWordLearned("quasar", dateKey = "2026-12-09", nowMillis = 3000L)

        assertEquals(
            listOf(DateWordCount("2026-12-10", 2), DateWordCount("2026-12-09", 1)),
            repo.getLearnedDateCounts(),
        )
        assertEquals(3, repo.observeLearnedWordCount().first())

        repo.deleteCustomBook("custom_temp")

        val countsAfterDelete = repo.getLearnedDateCounts()
        val wordsAfterDelete = repo.getLearnedWordsByDates(setOf("2026-12-10", "2026-12-09"))
        assertEquals(listOf(DateWordCount("2026-12-10", 1)), countsAfterDelete)
        assertEquals(1, wordsAfterDelete.size)
        assertEquals("2026-12-10", wordsAfterDelete[0].first)
        assertEquals("inspect", wordsAfterDelete[0].second.wordLower)
        assertEquals(1, repo.observeLearnedWordCount().first())
        assertEquals(1, repo.observeRecentLearnedCount(setOf("2026-12-10", "2026-12-09")).first())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun deletingCustomBookImmediatelyUpdatesStatsSummaryAndWordbookCounts() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())
        repo.saveCustomBook(
            dictKey = "custom_unique",
            name = "自定义独有词书",
            words = listOf(
                WordEntry(0L, "custom_unique", "zephyr", "zephyr", "", "", listOf(TransItem("n", "微风")), emptyList(), emptyList()),
            ),
        )

        repo.markWordLearned("inspect", dateKey = "2026-12-10", nowMillis = 1000L)
        repo.markWordLearned("zephyr", dateKey = "2026-12-10", nowMillis = 2000L)

        val customWb = repo.createWordbook("专项词本", nowMillis = 100L)
        repo.addWordToWordbook(WordbookIds.DEFAULT_VOCAB, "inspect", nowMillis = 200L)
        repo.addWordToWordbook(WordbookIds.DEFAULT_VOCAB, "zephyr", nowMillis = 300L)
        repo.addWordToWordbook(customWb.id, "zephyr", nowMillis = 400L)

        var latestSummary: StatsSummary? = null
        var latestWordbooks: List<WordbookMeta> = emptyList()
        val statsJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repo.observeStatsSummary(rangeDays = 7).collect { latestSummary = it }
        }
        val wordbooksJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repo.observeWordbooks().collect { latestWordbooks = it }
        }

        // Before deletion: both built-in and custom words count in stats & wordbooks
        assertEquals(2, repo.getStatsSummary(rangeDays = 7).totalLearnedWords)
        assertEquals(2, repo.observeStatsSummary(rangeDays = 7).first().totalLearnedWords)
        assertEquals(2, latestSummary?.totalLearnedWords)

        val booksBefore = repo.getAllWordbooks().associateBy { it.id }
        val observedBooksBefore = repo.observeWordbooks().first().associateBy { it.id }
        assertEquals(2, booksBefore[WordbookIds.DEFAULT_VOCAB]?.wordCount)
        assertEquals(1, booksBefore[customWb.id]?.wordCount)
        assertEquals(2, observedBooksBefore[WordbookIds.DEFAULT_VOCAB]?.wordCount)
        assertEquals(1, observedBooksBefore[customWb.id]?.wordCount)
        assertEquals(2, latestWordbooks.associateBy { it.id }[WordbookIds.DEFAULT_VOCAB]?.wordCount)
        assertEquals(1, latestWordbooks.associateBy { it.id }[customWb.id]?.wordCount)

        // Delete custom book -> orphaned "zephyr" must immediately drop from stats & wordbook badges
        repo.deleteCustomBook("custom_unique")

        assertEquals(1, repo.getStatsSummary(rangeDays = 7).totalLearnedWords)
        assertEquals(1, repo.observeStatsSummary(rangeDays = 7).first().totalLearnedWords)
        assertEquals(1, latestSummary?.totalLearnedWords)

        val booksAfter = repo.getAllWordbooks().associateBy { it.id }
        val observedBooksAfter = repo.observeWordbooks().first().associateBy { it.id }
        val liveBooksAfter = latestWordbooks.associateBy { it.id }

        val defaultWordsAfter = repo.getWordsInWordbook(WordbookIds.DEFAULT_VOCAB)
        val customWordsAfter = repo.getWordsInWordbook(customWb.id)
        assertEquals(listOf("inspect"), defaultWordsAfter.map { it.wordLower })
        assertTrue(customWordsAfter.isEmpty())

        assertEquals(defaultWordsAfter.size, booksAfter[WordbookIds.DEFAULT_VOCAB]?.wordCount)
        assertEquals(customWordsAfter.size, booksAfter[customWb.id]?.wordCount)
        assertEquals(defaultWordsAfter.size, observedBooksAfter[WordbookIds.DEFAULT_VOCAB]?.wordCount)
        assertEquals(customWordsAfter.size, observedBooksAfter[customWb.id]?.wordCount)
        assertEquals(defaultWordsAfter.size, liveBooksAfter[WordbookIds.DEFAULT_VOCAB]?.wordCount)
        assertEquals(customWordsAfter.size, liveBooksAfter[customWb.id]?.wordCount)

        statsJob.cancel()
        wordbooksJob.cancel()
    }

    @Test
    fun addStudySecondsAccumulatesPerDateAndIgnoresNonPositive() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())

        repo.addStudySeconds(0, dateKey = "2026-12-10")
        repo.addStudySeconds(-25, dateKey = "2026-12-10")
        assertTrue(repo.getAllDailyStats().isEmpty())

        repo.addStudySeconds(45, dateKey = "2026-12-10")
        repo.addStudySeconds(75, dateKey = "2026-12-10")
        repo.addStudySeconds(30, dateKey = "2026-12-11")

        val byDate = repo.getAllDailyStats().associateBy { it.dateKey }
        assertEquals(120, byDate["2026-12-10"]?.studySeconds)
        assertEquals(30, byDate["2026-12-11"]?.studySeconds)
    }

    @Test
    fun activeBookProgressAndWordbookExportRestoreWorkCleanly() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())
        repo.markWordLearned("inspect", dateKey = "2026-12-10", nowMillis = 1000L)

        val active = repo.getActiveBookProgress("CET4")
        assertEquals("CET4", active.dictKey)
        assertEquals(2, active.totalCount)
        assertEquals(1, active.learnedCount)
        assertEquals(1, active.unlearnedCount)
        assertEquals(active, repo.observeActiveBookProgress("CET4").first())

        val customWb = repo.createWordbook("专项词本", nowMillis = 100L)
        repo.addWordToWordbook(customWb.id, "vivid", nowMillis = 200L)
        val (exportedBooks, exportedEntries) = repo.getAllWordbookExportData()
        assertEquals(2, exportedBooks.size)
        assertEquals(listOf("vivid" to 200L), exportedEntries[customWb.id])

        // Legacy restore adds default_vocab favorites while preserving existing custom wordbooks
        repo.restoreLearningData(
            backup = FullBackupData(
                progress = emptyList(),
                dailyStats = emptyList(),
                wordbooks = listOf(
                    WordbookBackupItem(
                        id = WordbookIds.DEFAULT_VOCAB,
                        name = WordbookIds.DEFAULT_VOCAB_NAME,
                        isDefault = true,
                        entries = listOf(WordbookBackupEntry("inspect", addedMillis = 300L)),
                    ),
                ),
                isLegacyWordbookFormat = true,
            ),
            mode = RestoreMode.OVERWRITE,
        )
        assertTrue(repo.isWordInDefaultVocab("inspect"))
        assertTrue(repo.getAllWordbooks().any { it.id == customWb.id })
        assertEquals(listOf("vivid"), repo.getWordsInWordbook(customWb.id).map { it.wordLower })
    }
}
