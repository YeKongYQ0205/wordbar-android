package io.github.wordbar.data

import io.github.wordbar.model.DailyStat
import io.github.wordbar.model.VirtualDictKeys
import io.github.wordbar.model.WordProgress
import io.github.wordbar.model.WordbookIds
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomWordRepositoryTest {

    @Test
    fun getAllDictsCachesReadOnlyCatalogWordLowersAcrossCalls() = runTest {
        val catalogDao = InMemoryCatalogDao()
        val userDao = InMemoryUserDao()
        val repo = RoomWordRepository(catalogDao, userDao)

        repo.markWordLearned("inspect", dateKey = "2026-12-10", nowMillis = 1000L)

        val first = repo.getAllDicts()
        assertEquals(1, first.size)
        assertEquals(1, first[0].learnedCount)
        assertEquals(1, first[0].unlearnedCount)
        assertEquals(1, catalogDao.wordLowersQueries)

        val second = repo.getAllDicts()
        assertEquals(1, second.size)
        assertEquals("Catalog lowers must be cached instead of re-querying SQLite", 1, catalogDao.wordLowersQueries)
    }

    @Test
    fun toggleFavoriteDelegatesToDefaultVocabWithoutMutatingProgressOrDailyStats() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())

        @Suppress("DEPRECATION")
        val favOn = repo.toggleFavorite("inspect", nowMillis = 1000L)
        @Suppress("DEPRECATION")
        assertTrue(favOn.isFavorite)
        assertEquals(0, favOn.seenCount)
        assertNull(favOn.learnedDate)
        assertTrue(repo.isWordInDefaultVocab("inspect"))
        assertNull(repo.getProgress("inspect"))
        assertTrue(repo.getAllDailyStats().isEmpty())

        @Suppress("DEPRECATION")
        val favOff = repo.toggleFavorite("inspect", nowMillis = 2000L)
        @Suppress("DEPRECATION")
        assertFalse(favOff.isFavorite)
        assertEquals(0, favOff.seenCount)
        assertFalse(repo.isWordInDefaultVocab("inspect"))
        assertTrue(repo.getAllDailyStats().isEmpty())
    }

    @Test
    fun searchWordsFiltersOutJsonKeyFalsePositivesAndSupportsVirtualScope() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())

        val posHits = repo.searchWords("pos")
        assertTrue("Searching JSON key 'pos' must not return words whose trans_json only has {\"pos\":...}", posHits.isEmpty())

        val substrHits = repo.searchWords("spect")
        assertEquals(listOf("inspect"), substrHits.map { it.wordLower })

        repo.toggleDefaultFavorite("vivid", nowMillis = 1000L)
        @Suppress("DEPRECATION")
        val favOnly = repo.searchWords("生", dictKey = VirtualDictKeys.FAVORITES)
        assertEquals(listOf("vivid"), favOnly.map { it.wordLower })
    }

    @Test
    fun restoreLearningDataSupportsMergeAndOverwriteModes() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())
        repo.markWordLearned("inspect", dateKey = "2026-12-10", nowMillis = 5000L)
        repo.addStudySeconds(90, dateKey = "2026-12-10")
        @Suppress("DEPRECATION")
        repo.incrementShown(dateKey = "2026-12-10", delta = 40)

        // Merge keeps existing learned progress for 'inspect', adds 'vivid' + favorite, and takes max per-date metrics
        repo.restoreLearningData(
            progress = listOf(
                WordProgress(wordLower = "inspect", learnedDate = null, lastReviewedMillis = 1000L, seenCount = 1),
                WordProgress(
                    wordLower = "vivid",
                    learnedDate = "2026-12-09",
                    learnedMillis = 2000L,
                    seenCount = 2,
                    isFavorite = true,
                ),
            ),
            dailyStats = listOf(
                DailyStat(
                    dateKey = "2026-12-10",
                    shownCount = 15,
                    learnedCount = 9,
                    reviewedCount = 4,
                    studySeconds = 240,
                ),
            ),
            mode = RestoreMode.MERGE_LATEST,
        )
        assertEquals("2026-12-10", repo.getProgress("inspect")?.learnedDate)
        assertEquals("2026-12-09", repo.getProgress("vivid")?.learnedDate)
        assertTrue(repo.isWordInDefaultVocab("vivid"))
        val mergedDay = repo.getAllDailyStats().associateBy { it.dateKey }["2026-12-10"]
        assertEquals(41, mergedDay?.shownCount)
        assertEquals(9, mergedDay?.learnedCount)
        assertEquals(4, mergedDay?.reviewedCount)
        assertEquals(240, mergedDay?.studySeconds)

        // Overwrite replaces progress & daily_stats cleanly while keeping wordbooks intact
        repo.restoreLearningData(
            progress = listOf(
                WordProgress(wordLower = "vivid", learnedDate = null, lastReviewedMillis = 3000L, seenCount = 1),
            ),
            dailyStats = listOf(
                DailyStat(dateKey = "2026-12-10", shownCount = 5, learnedCount = 1, reviewedCount = 2, studySeconds = 60),
            ),
            mode = RestoreMode.OVERWRITE,
        )
        assertNull(repo.getProgress("inspect"))
        assertNull(repo.getProgress("vivid")?.learnedDate)
        assertEquals(3000L, repo.getProgress("vivid")?.lastReviewedMillis)
        @Suppress("DEPRECATION")
        assertEquals(5, repo.getTodayShown("2026-12-10"))
        assertTrue(repo.getAllWordbooks().any { it.id == WordbookIds.DEFAULT_VOCAB })
    }
}
