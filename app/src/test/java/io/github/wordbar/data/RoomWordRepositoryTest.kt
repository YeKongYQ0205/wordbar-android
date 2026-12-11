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

    @Test
    fun overwriteRestoreDistinguishesLegacyPreservationFromV3Replacement() = runTest {
        val repo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())
        repo.markWordLearned("inspect", dateKey = "2026-12-01", nowMillis = 1000L)
        repo.toggleDefaultFavorite("oldfav", nowMillis = 1500L)
        val existingCustom = repo.createWordbook("已有词本", nowMillis = 2000L)
        repo.addWordToWordbook(existingCustom.id, "vivid", nowMillis = 2500L)

        // 1. Legacy v2 OVERWRITE replaces progress, daily stats, and default_vocab entries while preserving v2 custom wordbooks
        val legacyJson = """
            {
              "version": 2,
              "exportedAtMillis": 1700000005000,
              "progress": [
                { "wordLower": "vivid", "mastery": "KNOWN", "isFavorite": false, "seenCount": 2, "lastUpdatedMillis": 1700000000000 },
                { "wordLower": "inspect", "mastery": "NEW", "isFavorite": true, "seenCount": 1, "lastUpdatedMillis": 1700000001000 }
              ],
              "dailyStats": [
                { "dateKey": "2026-12-10", "shownCount": 18, "markedCount": 4 }
              ]
            }
        """.trimIndent()
        val legacyParsed = DictImporterExporter.parseFullBackupJson(legacyJson)
        assertTrue(legacyParsed.isLegacyWordbookFormat)
        repo.restoreLearningData(legacyParsed, RestoreMode.OVERWRITE)

        assertNull("Old learned word should be cleared by OVERWRITE", repo.getProgress("inspect"))
        assertEquals(2, repo.getProgress("vivid")?.seenCount)
        assertFalse("Old default_vocab entry should be replaced", repo.isWordInDefaultVocab("oldfav"))
        assertTrue("Legacy favorite should be restored into default_vocab", repo.isWordInDefaultVocab("inspect"))
        assertTrue(
            "Existing v2 custom wordbook must survive legacy OVERWRITE",
            repo.getAllWordbooks().any { it.id == existingCustom.id && it.name == "已有词本" },
        )
        assertEquals(listOf("vivid"), repo.getWordsInWordbook(existingCustom.id).map { it.wordLower })

        // 2. v3 OVERWRITE replaces all custom wordbooks with the v3 backup's wordbooks
        val v3Json = DictImporterExporter.exportFullBackupJson(
            progress = listOf(
                WordProgress(
                    wordLower = "inspect",
                    learnedDate = "2026-12-11",
                    learnedMillis = 9000L,
                    lastReviewedMillis = 9500L,
                    seenCount = 3,
                ),
            ),
            dailyStats = listOf(
                DailyStat(dateKey = "2026-12-11", learnedCount = 1, reviewedCount = 2, studySeconds = 120, shownCount = 5),
            ),
            wordbooks = listOf(
                WordbookBackupItem(
                    id = WordbookIds.DEFAULT_VOCAB,
                    name = WordbookIds.DEFAULT_VOCAB_NAME,
                    isDefault = true,
                    entries = listOf(WordbookBackupEntry("vivid", addedMillis = 8000L)),
                ),
                WordbookBackupItem(
                    id = "wb_v3_custom",
                    name = "V3新词本",
                    isDefault = false,
                    createdMillis = 8100L,
                    entries = listOf(WordbookBackupEntry("inspect", addedMillis = 8200L)),
                ),
            ),
            nowMillis = 10_000L,
        )
        val v3Parsed = DictImporterExporter.parseFullBackupJson(v3Json)
        assertFalse(v3Parsed.isLegacyWordbookFormat)
        repo.restoreLearningData(v3Parsed, RestoreMode.OVERWRITE)

        assertNull(repo.getProgress("vivid"))
        assertEquals("2026-12-11", repo.getProgress("inspect")?.learnedDate)
        assertFalse(repo.isWordInDefaultVocab("inspect"))
        assertTrue(repo.isWordInDefaultVocab("vivid"))
        val booksAfterV3 = repo.getAllWordbooks()
        assertFalse("Old custom wordbook must be replaced by v3 OVERWRITE", booksAfterV3.any { it.id == existingCustom.id })
        assertTrue(booksAfterV3.any { it.id == "wb_v3_custom" && it.name == "V3新词本" })
        assertEquals(listOf("inspect"), repo.getWordsInWordbook("wb_v3_custom").map { it.wordLower })

        // 3. Export via getAllWordbookExportData + buildWordbookBackupItems, then MERGE_LATEST unions custom wordbooks
        val (exportedBooks, exportedEntries) = repo.getAllWordbookExportData()
        val exportedJson = DictImporterExporter.exportFullBackupJson(
            progress = repo.getAllProgress(),
            dailyStats = repo.getAllDailyStats(),
            wordbooks = DictImporterExporter.buildWordbookBackupItems(exportedBooks, exportedEntries),
            nowMillis = 11_000L,
        )
        val otherRepo = RoomWordRepository(InMemoryCatalogDao(), InMemoryUserDao())
        otherRepo.toggleDefaultFavorite("inspect", nowMillis = 100L)
        val mergedBook = otherRepo.createWordbook("V3新词本", nowMillis = 9000L)
        otherRepo.addWordToWordbook(mergedBook.id, "vivid", nowMillis = 9100L)
        otherRepo.restoreLearningData(DictImporterExporter.parseFullBackupJson(exportedJson), RestoreMode.MERGE_LATEST)

        assertTrue(otherRepo.isWordInDefaultVocab("inspect"))
        assertTrue(otherRepo.isWordInDefaultVocab("vivid"))
        assertEquals(
            setOf("inspect", "vivid"),
            otherRepo.getWordsInWordbook(mergedBook.id).map { it.wordLower }.toSet(),
        )
    }
}
