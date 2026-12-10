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
            val unknownExtras = pool.filter { id -> progressById[id]?.mastery == MasteryStatus.UNKNOWN }
            for (id in unknownExtras) {
                if (pool.size >= cap) break
                pool.add(id)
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

    private fun maxCap(): Int = max(baseSize + 4, (baseSize * 1.5).toInt())
}
