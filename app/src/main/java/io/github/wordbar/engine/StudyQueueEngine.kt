package io.github.wordbar.engine

import io.github.wordbar.model.MasteryStatus
import io.github.wordbar.model.PlayOrder
import io.github.wordbar.model.WordProgress
import kotlin.math.max
import kotlin.random.Random

class StudyQueueEngine(
    private val random: Random = Random.Default,
) {
    private val queue = ArrayList<Long>()
    private var baseSize = 0
    private var idx = 0

    var fellBackBecauseAllKnown: Boolean = false
        private set

    fun rebuild(
        orderedIds: LongArray,
        progressById: Map<Long, WordProgress>,
        order: PlayOrder,
        skipKnown: Boolean,
        boostUnknown: Boolean,
    ) {
        queue.clear()
        idx = 0
        fellBackBecauseAllKnown = false

        if (orderedIds.isEmpty()) {
            baseSize = 0
            return
        }

        val pool = if (skipKnown) {
            val filtered = ArrayList<Long>(orderedIds.size)
            for (id in orderedIds) {
                val p = progressById[id]
                if (p == null || p.mastery != MasteryStatus.KNOWN) {
                    filtered.add(id)
                }
            }
            if (filtered.isEmpty()) {
                fellBackBecauseAllKnown = true
                orderedIds.toCollection(ArrayList(orderedIds.size))
            } else {
                filtered
            }
        } else {
            orderedIds.toCollection(ArrayList(orderedIds.size))
        }

        baseSize = pool.size

        if (boostUnknown && pool.size > 1) {
            val cap = maxCap()
            if (order == PlayOrder.SEQ) {
                // Interleave extra copies of UNKNOWN words ~6-9 slots ahead of their occurrence
                // instead of dumping all extras at the very end of the dictionary.
                val extraEntries = mutableListOf<Pair<Int, Long>>()
                pool.forEachIndexed { pos, id ->
                    val prog = progressById[id]
                    if (prog?.mastery == MasteryStatus.UNKNOWN) {
                        val copies = if (prog.unknownStreak >= 3) 2 else 1
                        repeat(copies) { copyIdx ->
                            val targetPos = (pos + 6 + copyIdx * 7).coerceAtMost(pool.size)
                            extraEntries.add(targetPos to id)
                        }
                    }
                }
                var inserted = 0
                for ((origTarget, id) in extraEntries.sortedBy { it.first }) {
                    if (pool.size >= cap) break
                    val actualPos = (origTarget + inserted).coerceIn(0, pool.size)
                    pool.add(actualPos, id)
                    inserted++
                }
            } else {
                val unknownExtras = pool.filter { id -> progressById[id]?.mastery == MasteryStatus.UNKNOWN }
                for (id in unknownExtras) {
                    if (pool.size >= cap) break
                    pool.add(id)
                    if ((progressById[id]?.unknownStreak ?: 0) >= 3 && pool.size < cap) {
                        pool.add(id)
                    }
                }
            }
        }

        if (order == PlayOrder.RAND && pool.size > 1) {
            for (i in pool.size - 1 downTo 1) {
                val j = random.nextInt(i + 1)
                val tmp = pool[i]
                pool[i] = pool[j]
                pool[j] = tmp
            }
        }

        queue.addAll(pool)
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

    /** Removes any upcoming copies of wordId after the current cursor. */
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

    fun enqueueSoon(wordId: Long, offsetRange: IntRange = 3..8) {
        if (queue.isEmpty() || queue.size >= maxCap()) return
        val minOff = max(1, offsetRange.first)
        val maxOff = max(minOff, offsetRange.last)
        val offset = if (minOff == maxOff) minOff else random.nextInt(minOff, maxOff + 1)
        val insertPos = (idx + offset).coerceIn(idx + 1, queue.size)
        queue.add(insertPos, wordId)
    }

    fun position(): Pair<Int, Int> {
        if (queue.isEmpty()) return Pair(0, 0)
        return Pair(idx + 1, queue.size)
    }

    fun size(): Int = queue.size

    private fun maxCap(): Int = max(baseSize + 4, (baseSize * 1.5).toInt())
}
