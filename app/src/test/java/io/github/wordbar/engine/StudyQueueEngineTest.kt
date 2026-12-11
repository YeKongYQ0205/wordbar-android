package io.github.wordbar.engine

import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlayOrder
import io.github.wordbar.model.WordProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StudyQueueEngineTest {

    @Test
    fun emptyPoolSafelyReturnsNullWithoutCrashing() {
        val engine = StudyQueueEngine(Random(42))
        engine.rebuild(
            orderedIds = LongArray(0),
            progressById = emptyMap(),
            order = PlayOrder.SEQ,
            skipKnown = true,
            boostUnknown = false,
        )
        assertNull(engine.currentId())
        assertEquals(Pair<Long?, Boolean>(null, false), engine.nextId())
        assertNull(engine.prevId())
        assertEquals(Pair(0, 0), engine.position())
    }

    @Test
    fun sequentialModePreservesOrderAndWrapsBothDirections() {
        val engine = StudyQueueEngine(Random(42))
        engine.rebuild(
            orderedIds = longArrayOf(10L, 20L, 30L),
            progressById = emptyMap(),
            order = PlayOrder.SEQ,
            skipKnown = false,
            boostUnknown = false,
        )
        assertEquals(10L, engine.currentId())
        assertEquals(Pair(1, 3), engine.position())

        assertEquals(Pair(20L, false), engine.nextId())
        assertEquals(Pair(30L, false), engine.nextId())
        assertEquals(Pair(10L, true), engine.nextId()) // wrappedAround = true

        assertEquals(30L, engine.prevId()) // wraps backwards from 0 -> last
        assertEquals(Pair(3, 3), engine.position())
    }

    @Test
    fun randomModeShufflesDeterministicSeedWithoutLosingIds() {
        val ids = LongArray(20) { (it + 1).toLong() }
        val engine = StudyQueueEngine(Random(12345))
        engine.rebuild(ids, emptyMap(), PlayOrder.RAND, skipKnown = false, boostUnknown = false)

        val visited = mutableListOf<Long>()
        visited.add(engine.currentId()!!)
        repeat(19) {
            val (next, wrapped) = engine.nextId()
            assertFalse(wrapped)
            visited.add(next!!)
        }
        assertEquals(ids.toSet(), visited.toSet())
        assertNotEquals(ids.toList(), visited)
    }

    @Test
    fun skipKnownFiltersKnownWordsAndFallsBackWhenAllKnown() {
        val ids = longArrayOf(1L, 2L, 3L, 4L)
        val partialProgress = mapOf(
            1L to WordProgress("a", mastery = MasteryStatus.KNOWN),
            3L to WordProgress("c", mastery = MasteryStatus.KNOWN),
        )
        val engine = StudyQueueEngine(Random(1))
        engine.rebuild(ids, partialProgress, PlayOrder.SEQ, skipKnown = true, boostUnknown = false)
        assertEquals(Pair(1, 2), engine.position())
        assertEquals(2L, engine.currentId())
        assertEquals(Pair(4L, false), engine.nextId())

        // All words known -> must fall back to full pool instead of empty
        val allKnown = ids.associateWith { WordProgress("w$it", mastery = MasteryStatus.KNOWN) }
        engine.rebuild(ids, allKnown, PlayOrder.SEQ, skipKnown = true, boostUnknown = false)
        assertEquals(Pair(1, 4), engine.position())
        assertEquals(1L, engine.currentId())
    }

    @Test
    fun boostUnknownReinsertsWordSoonWithBoundedQueueCap() {
        val ids = LongArray(10) { (it + 1).toLong() }
        val engine = StudyQueueEngine(Random(7))
        engine.rebuild(ids, emptyMap(), PlayOrder.SEQ, skipKnown = false, boostUnknown = true)

        assertEquals(1L, engine.currentId())
        engine.enqueueSoon(wordId = 1L, offsetRange = 3..5)

        val upcoming = mutableListOf<Long>()
        repeat(6) {
            upcoming.add(engine.nextId().first!!)
        }
        assertTrue("Word 1L should reappear within 6 steps, got $upcoming", 1L in upcoming)

        // Repeated enqueues must cap total queue growth at 1.5x base size (15)
        repeat(50) {
            engine.enqueueSoon(wordId = 1L, offsetRange = 2..4)
        }
        assertTrue(engine.position().second <= 15)
    }

    @Test
    fun seekToRestoresPersistedWordIfPresent() {
        val ids = longArrayOf(100L, 200L, 300L)
        val engine = StudyQueueEngine(Random(1))
        engine.rebuild(ids, emptyMap(), PlayOrder.SEQ, skipKnown = false, boostUnknown = false)
        assertTrue(engine.seekTo(200L))
        assertEquals(200L, engine.currentId())
        assertEquals(Pair(2, 3), engine.position())
        assertFalse(engine.seekTo(999L))
    }

    @Test
    fun sequentialModeInterleavesBoostedUnknownWordsInsteadOfAppendingAllAtEnd() {
        val ids = LongArray(30) { (it + 1).toLong() }
        val progress = mapOf(
            2L to WordProgress("w2", mastery = MasteryStatus.UNKNOWN, unknownStreak = 2),
        )
        val engine = StudyQueueEngine(Random(1))
        engine.rebuild(ids, progress, PlayOrder.SEQ, skipKnown = false, boostUnknown = true)

        val visited = mutableListOf(engine.currentId()!!)
        repeat(14) {
            visited.add(engine.nextId().first!!)
        }
        val occurrencesInFirst15 = visited.count { it == 2L }
        assertTrue(
            "Boosted unknown word 2L should reappear within first 15 items in SEQ mode, got $visited",
            occurrencesInFirst15 >= 2,
        )
    }

    @Test
    fun singleItemQueueDoesNotTriggerEndlessWrapReloads() {
        val engine = StudyQueueEngine(Random(1))
        engine.rebuild(longArrayOf(42L), emptyMap(), PlayOrder.SEQ, skipKnown = false, boostUnknown = false)
        val (id, wrapped) = engine.nextId()
        assertEquals(42L, id)
        assertFalse(wrapped)
    }

    @Test
    fun removeAllAndAdvanceRemovesAllDuplicatesAndAdvancesCleanly() {
        val engine = StudyQueueEngine(Random(1))
        engine.rebuild(longArrayOf(1L, 2L, 3L), emptyMap(), PlayOrder.SEQ, skipKnown = false, boostUnknown = false)
        engine.enqueueSoon(1L, offsetRange = 2..2)
        assertEquals(4, engine.size())

        val wrapped = engine.removeAllAndAdvance(1L)
        assertFalse(wrapped)
        assertEquals(2L, engine.currentId())
        assertEquals(2, engine.size())
    }
}
