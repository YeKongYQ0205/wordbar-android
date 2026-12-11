package io.github.wordbar.engine

import io.github.wordbar.model.PlayOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StudyQueueEngineTest {

    @Test
    fun emptyPoolSafelyReturnsNullAndHandlesNavigationAndRemovalWithoutCrashing() {
        val engine = StudyQueueEngine(Random(42))
        engine.rebuild(orderedIds = LongArray(0), order = PlayOrder.SEQ)

        assertEquals(0, engine.size())
        assertNull(engine.currentId())
        assertEquals(Pair<Long?, Boolean>(null, false), engine.nextId())
        assertNull(engine.prevId())
        assertFalse(engine.seekTo(1L))
        assertEquals(Pair(0, 0), engine.position())

        assertTrue(engine.removeAllAndAdvance(1L))
        assertEquals(0, engine.size())
        assertNull(engine.currentId())
        assertEquals(Pair(0, 0), engine.position())
    }

    @Test
    fun sequentialModePreservesOrderAndWrapsBothDirections() {
        val engine = StudyQueueEngine(Random(42))
        engine.rebuild(orderedIds = longArrayOf(10L, 20L, 30L), order = PlayOrder.SEQ)

        assertEquals(3, engine.size())
        assertEquals(10L, engine.currentId())
        assertEquals(Pair(1, 3), engine.position())

        assertEquals(Pair(20L, false), engine.nextId())
        assertEquals(Pair(2, 3), engine.position())

        assertEquals(Pair(30L, false), engine.nextId())
        assertEquals(Pair(3, 3), engine.position())

        assertEquals(Pair(10L, true), engine.nextId()) // wrappedAround = true
        assertEquals(Pair(1, 3), engine.position())

        assertEquals(30L, engine.prevId()) // wraps backwards from 0 -> last
        assertEquals(Pair(3, 3), engine.position())

        assertEquals(20L, engine.prevId())
        assertEquals(Pair(2, 3), engine.position())
    }

    @Test
    fun randomModeShufflesDeterministicSeedWithoutLosingOrDuplicatingIds() {
        val ids = LongArray(20) { (it + 1).toLong() }
        val engine1 = StudyQueueEngine(Random(12345))
        engine1.rebuild(ids, PlayOrder.RAND)

        val visited = mutableListOf(engine1.currentId()!!)
        repeat(19) {
            val (next, wrapped) = engine1.nextId()
            assertFalse(wrapped)
            visited.add(next!!)
        }
        assertEquals(20, visited.size)
        assertEquals(ids.toSet(), visited.toSet())
        assertNotEquals(ids.toList(), visited)

        val (wrappedId, wrapped) = engine1.nextId()
        assertTrue(wrapped)
        assertEquals(visited.first(), wrappedId)

        // Same seed produces the exact same shuffle order
        val engine2 = StudyQueueEngine(Random(12345))
        engine2.rebuild(ids, PlayOrder.RAND)
        val visited2 = mutableListOf(engine2.currentId()!!)
        repeat(19) {
            visited2.add(engine2.nextId().first!!)
        }
        assertEquals(visited, visited2)
    }

    @Test
    fun removeAllAndAdvanceRemovesFirstMiddleAndLastCleanly() {
        // Removing first element advances to second without wrapping
        val firstEngine = StudyQueueEngine(Random(1))
        firstEngine.rebuild(longArrayOf(10L, 20L, 30L), PlayOrder.SEQ)
        assertFalse(firstEngine.removeAllAndAdvance(10L))
        assertEquals(20L, firstEngine.currentId())
        assertEquals(2, firstEngine.size())
        assertEquals(Pair(1, 2), firstEngine.position())

        // Removing middle element advances to third without wrapping
        val middleEngine = StudyQueueEngine(Random(1))
        middleEngine.rebuild(longArrayOf(10L, 20L, 30L), PlayOrder.SEQ)
        middleEngine.nextId() // at 20L
        assertFalse(middleEngine.removeAllAndAdvance(20L))
        assertEquals(30L, middleEngine.currentId())
        assertEquals(2, middleEngine.size())
        assertEquals(Pair(2, 2), middleEngine.position())

        // Removing last element wraps back to first and returns wrapped = true
        val lastEngine = StudyQueueEngine(Random(1))
        lastEngine.rebuild(longArrayOf(10L, 20L, 30L), PlayOrder.SEQ)
        assertTrue(lastEngine.seekTo(30L))
        assertTrue(lastEngine.removeAllAndAdvance(30L))
        assertEquals(10L, lastEngine.currentId())
        assertEquals(2, lastEngine.size())
        assertEquals(Pair(1, 2), lastEngine.position())

        // Removing duplicate occurrences removes all copies and advances cleanly
        val dupEngine = StudyQueueEngine(Random(1))
        dupEngine.rebuild(longArrayOf(10L, 20L, 10L, 30L), PlayOrder.SEQ)
        assertFalse(dupEngine.removeAllAndAdvance(10L))
        assertEquals(20L, dupEngine.currentId())
        assertEquals(2, dupEngine.size())
        assertEquals(Pair(30L, false), dupEngine.nextId())
    }

    @Test
    fun removeAllAndAdvanceOnSoleRemainingElementEmptiesQueueAndReturnsTrue() {
        val engine = StudyQueueEngine(Random(1))
        engine.rebuild(longArrayOf(42L), PlayOrder.SEQ)

        assertTrue(engine.removeAllAndAdvance(42L))
        assertEquals(0, engine.size())
        assertNull(engine.currentId())
        assertEquals(Pair(0, 0), engine.position())
    }

    @Test
    fun focusWordJumpsToExistingOrInsertsMissingAtCursor() {
        val engine = StudyQueueEngine(Random(1))
        engine.rebuild(longArrayOf(10L, 20L, 30L), PlayOrder.SEQ)

        // Jump to existing word without altering queue size
        engine.focusWord(30L)
        assertEquals(30L, engine.currentId())
        assertEquals(3, engine.size())
        assertEquals(Pair(3, 3), engine.position())

        // Insert missing word at current cursor (index 1)
        assertTrue(engine.seekTo(20L))
        engine.focusWord(99L)
        assertEquals(99L, engine.currentId())
        assertEquals(4, engine.size())
        assertEquals(Pair(2, 4), engine.position())
        assertEquals(Pair(20L, false), engine.nextId())
        assertEquals(99L, engine.prevId())
        assertEquals(10L, engine.prevId())

        // Focus word on empty queue inserts cleanly as sole item
        val emptyEngine = StudyQueueEngine(Random(1))
        emptyEngine.rebuild(LongArray(0), PlayOrder.SEQ)
        emptyEngine.focusWord(77L)
        assertEquals(77L, emptyEngine.currentId())
        assertEquals(1, emptyEngine.size())
        assertEquals(Pair(1, 1), emptyEngine.position())
    }

    @Test
    fun seekToRestoresPersistedWordIfPresent() {
        val engine = StudyQueueEngine(Random(1))
        engine.rebuild(longArrayOf(100L, 200L, 300L), PlayOrder.SEQ)

        assertTrue(engine.seekTo(200L))
        assertEquals(200L, engine.currentId())
        assertEquals(Pair(2, 3), engine.position())

        assertFalse(engine.seekTo(999L))
        assertEquals(200L, engine.currentId())
        assertEquals(Pair(2, 3), engine.position())
    }

    @Test
    fun singleItemQueueDoesNotTriggerEndlessWrapReloads() {
        val engine = StudyQueueEngine(Random(1))
        engine.rebuild(longArrayOf(42L), PlayOrder.SEQ)

        val (id, wrapped) = engine.nextId()
        assertEquals(42L, id)
        assertFalse(wrapped)
        assertEquals(42L, engine.prevId())
        assertEquals(Pair(1, 1), engine.position())
    }

    @Test
    fun rebuildResetsCursorAndDoesNotMutateCallerArray() {
        val ids = longArrayOf(1L, 2L, 3L, 4L, 5L)
        val snapshot = ids.copyOf()
        val engine = StudyQueueEngine(Random(99))
        engine.rebuild(ids, PlayOrder.RAND)
        assertArrayEquals(snapshot, ids)

        engine.nextId()
        engine.nextId()
        engine.rebuild(longArrayOf(9L, 8L), PlayOrder.SEQ)
        assertEquals(9L, engine.currentId())
        assertEquals(Pair(1, 2), engine.position())
    }
}
