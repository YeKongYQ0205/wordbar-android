package io.github.wordbar.overlay

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Accumulates active study seconds in memory and flushes every [flushThresholdSeconds]
 * or immediately when drained on pause, screen-off, hide, or service destruction.
 */
class StudyTimerAccumulator(
    val flushThresholdSeconds: Int = DEFAULT_FLUSH_THRESHOLD_SECONDS,
) {
    private val lock = Any()
    private var pendingSeconds: Int = 0

    init {
        require(flushThresholdSeconds > 0) { "flushThresholdSeconds must be positive" }
    }

    /**
     * Records a 1-second tick if [isActive] is true.
     * Returns the batch size (>= [flushThresholdSeconds]) when the flush threshold is reached,
     * or 0 while still accumulating or inactive.
     */
    fun tick(isActive: Boolean): Int = synchronized(lock) {
        if (!isActive) return 0
        pendingSeconds += 1
        if (pendingSeconds >= flushThresholdSeconds) {
            val toFlush = pendingSeconds
            pendingSeconds = 0
            toFlush
        } else {
            0
        }
    }

    /**
     * Drains and resets any accumulated pending seconds, returning 0 if nothing is pending.
     */
    fun drain(): Int = synchronized(lock) {
        val toFlush = pendingSeconds
        pendingSeconds = 0
        toFlush
    }

    fun pendingCount(): Int = synchronized(lock) { pendingSeconds }

    /**
     * Collects [activeFlow] and accumulates 1-second ticks only while active, flushing via [onFlush]
     * inside [flushScope] every [flushThresholdSeconds] and immediately whenever becoming inactive.
     * Suspends with zero wakeups while [activeFlow] emits false.
     */
    suspend fun observeAndTrack(
        activeFlow: Flow<Boolean>,
        flushScope: CoroutineScope,
        tickIntervalMs: Long = 1_000L,
        onFlush: suspend (Int) -> Unit,
    ) {
        activeFlow
            .distinctUntilChanged()
            .collectLatest { isActive ->
                if (isActive) {
                    while (currentCoroutineContext().isActive) {
                        delay(tickIntervalMs)
                        val batch = tick(isActive = true)
                        if (batch > 0) {
                            flushScope.launch { onFlush(batch) }
                        }
                    }
                } else {
                    val remaining = drain()
                    if (remaining > 0) {
                        flushScope.launch { onFlush(remaining) }
                    }
                }
            }
    }

    companion object {
        const val DEFAULT_FLUSH_THRESHOLD_SECONDS = 30
    }
}
