package io.github.wordbar.engine

import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlayOrder
import io.github.wordbar.model.WordProgress
import kotlin.random.Random

class StudyQueueEngine(
    private val random: Random = Random.Default,
) {
    private val queue = ArrayList<Long>()
    private var idx = 0
    private var fellBackFlag = false

    @Deprecated("v1 bridge — remove in Task 2.2")
    val fellBackBecauseAllKnown: Boolean
        get() = fellBackFlag

    fun rebuild(
        orderedIds: LongArray,
        order: PlayOrder,
    ) {
        queue.clear()
        idx = 0
        fellBackFlag = false

        if (orderedIds.isEmpty()) return

        queue.ensureCapacity(orderedIds.size)
        for (id in orderedIds) {
            queue.add(id)
        }

        if (order == PlayOrder.RAND && queue.size > 1) {
            for (i in queue.size - 1 downTo 1) {
                val j = random.nextInt(i + 1)
                val tmp = queue[i]
                queue[i] = queue[j]
                queue[j] = tmp
            }
        }
    }

    @Deprecated("v1 bridge — remove in Task 2.2")
    @Suppress("DEPRECATION", "UNUSED_PARAMETER")
    fun rebuild(
        orderedIds: LongArray,
        progressById: Map<Long, WordProgress>,
        order: PlayOrder,
        skipKnown: Boolean,
        boostUnknown: Boolean,
    ) {
        if (orderedIds.isEmpty()) {
            rebuild(orderedIds, order)
            return
        }
        var fallback = false
        val effectiveIds = if (skipKnown) {
            val filtered = ArrayList<Long>(orderedIds.size)
            for (id in orderedIds) {
                if (progressById[id]?.mastery != MasteryStatus.KNOWN) {
                    filtered.add(id)
                }
            }
            if (filtered.isEmpty()) {
                fallback = true
                orderedIds
            } else {
                filtered.toLongArray()
            }
        } else {
            orderedIds
        }
        rebuild(effectiveIds, order)
        fellBackFlag = fallback
    }

    fun currentId(): Long? {
        if (queue.isEmpty()) return null
        return queue[idx % queue.size]
    }

    fun nextId(): Pair<Long?, Boolean> {
        if (queue.isEmpty()) return Pair(null, false)
        if (queue.size == 1) {
            idx = 0
            return Pair(queue[0], false)
        }
        val nextIndex = idx + 1
        val wrapped = nextIndex >= queue.size
        idx = if (wrapped) 0 else nextIndex
        return Pair(queue[idx], wrapped)
    }

    fun prevId(): Long? {
        if (queue.isEmpty()) return null
        idx = (idx - 1 + queue.size) % queue.size
        return queue[idx]
    }

    fun seekTo(wordId: Long): Boolean {
        val found = queue.indexOf(wordId)
        if (found >= 0) {
            idx = found
            return true
        }
        return false
    }

    /** Jumps directly to wordId, inserting it at current cursor if not already in the queue. */
    fun focusWord(wordId: Long) {
        if (seekTo(wordId)) return
        val insertAt = idx.coerceIn(0, queue.size)
        queue.add(insertAt, wordId)
        idx = insertAt
    }

    /**
     * Removes all occurrences of wordId from the queue and keeps idx pointed at the logical next word.
     * Returns true if the queue wrapped past the end or became empty.
     */
    fun removeAllAndAdvance(wordId: Long): Boolean {
        if (queue.isEmpty()) return true
        var removedBefore = 0
        var removedCurrent = false
        val iter = queue.listIterator()
        var origIndex = 0
        while (iter.hasNext()) {
            val v = iter.next()
            if (v == wordId) {
                iter.remove()
                if (origIndex < idx) removedBefore++
                if (origIndex == idx) removedCurrent = true
            }
            origIndex++
        }
        if (queue.isEmpty()) {
            idx = 0
            return true
        }
        var nextIdx = idx - removedBefore
        if (!removedCurrent) {
            nextIdx += 1
        }
        val wrapped = nextIdx >= queue.size
        idx = if (wrapped) 0 else nextIdx.coerceAtLeast(0)
        return wrapped
    }

    @Deprecated("v1 bridge — remove in Task 2.2")
    fun removeUpcoming(wordId: Long): Int {
        var removed = 0
        var i = queue.lastIndex
        while (i > idx) {
            if (queue[i] == wordId) {
                queue.removeAt(i)
                removed++
            }
            i--
        }
        return removed
    }

    @Deprecated("v1 bridge — remove in Task 2.2")
    @Suppress("UNUSED_PARAMETER")
    fun enqueueSoon(wordId: Long, offsetRange: IntRange = 3..8) = Unit

    fun position(): Pair<Int, Int> {
        if (queue.isEmpty()) return Pair(0, 0)
        return Pair(idx + 1, queue.size)
    }

    fun size(): Int = queue.size
}
