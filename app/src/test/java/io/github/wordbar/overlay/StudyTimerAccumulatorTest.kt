package io.github.wordbar.overlay

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudyTimerAccumulatorTest {

    @Test
    fun tickWhileInactiveAccumulatesZeroSecondsAndZeroPending() {
        val accumulator = StudyTimerAccumulator(flushThresholdSeconds = 30)

        repeat(45) {
            assertEquals(0, accumulator.tick(isActive = false))
        }
        assertEquals(0, accumulator.pendingCount())
        assertEquals(0, accumulator.drain())
    }

    @Test
    fun ticksAccumulateAndAutoFlushAt30Seconds() {
        val accumulator = StudyTimerAccumulator(flushThresholdSeconds = 30)

        repeat(29) { index ->
            assertEquals(0, accumulator.tick(isActive = true))
            assertEquals(index + 1, accumulator.pendingCount())
        }

        assertEquals(30, accumulator.tick(isActive = true))
        assertEquals(0, accumulator.pendingCount())

        repeat(29) {
            assertEquals(0, accumulator.tick(isActive = true))
        }
        assertEquals(30, accumulator.tick(isActive = true))
        assertEquals(0, accumulator.pendingCount())
    }

    @Test
    fun drainFlushesPartialSecondsAndResetsPending() {
        val accumulator = StudyTimerAccumulator(flushThresholdSeconds = 30)

        repeat(12) {
            assertEquals(0, accumulator.tick(isActive = true))
        }
        assertEquals(12, accumulator.pendingCount())

        assertEquals(12, accumulator.drain())
        assertEquals(0, accumulator.pendingCount())
        assertEquals(0, accumulator.drain())
    }

    @Test
    fun observeAndTrackFlushesEvery30sAndImmediatelyOnPauseOrScreenOff() = runTest {
        val accumulator = StudyTimerAccumulator(flushThresholdSeconds = 30)
        val activeFlow = MutableStateFlow(true)
        val flushed = mutableListOf<Int>()

        val job = launch {
            accumulator.observeAndTrack(
                activeFlow = activeFlow,
                flushScope = this@runTest,
                onFlush = { seconds -> flushed.add(seconds) },
            )
        }

        runCurrent()
        advanceTimeBy(29_000L)
        runCurrent()
        assertEquals(emptyList<Int>(), flushed)
        assertEquals(29, accumulator.pendingCount())

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(listOf(30), flushed)
        assertEquals(0, accumulator.pendingCount())

        // Study 14 more seconds then pause / screen off / lock
        advanceTimeBy(14_000L)
        runCurrent()
        assertEquals(14, accumulator.pendingCount())

        activeFlow.value = false
        runCurrent()
        assertEquals(listOf(30, 14), flushed)
        assertEquals(0, accumulator.pendingCount())

        // While inactive for 60s, zero ticks accumulate or flush
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(listOf(30, 14), flushed)
        assertEquals(0, accumulator.pendingCount())

        // Resume for 5s then simulate service destroy draining remaining seconds
        activeFlow.value = true
        runCurrent()
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(5, accumulator.pendingCount())

        val onDestroyFlush = accumulator.drain()
        assertEquals(5, onDestroyFlush)
        assertEquals(0, accumulator.pendingCount())

        job.cancel()
    }

    @Test
    fun observeAndTrackStartingInactiveProducesZeroFlushes() = runTest {
        val accumulator = StudyTimerAccumulator(flushThresholdSeconds = 30)
        val activeFlow = MutableStateFlow(false)
        val flushed = mutableListOf<Int>()

        val job = launch {
            accumulator.observeAndTrack(
                activeFlow = activeFlow,
                flushScope = this@runTest,
                onFlush = { seconds -> flushed.add(seconds) },
            )
        }

        runCurrent()
        advanceTimeBy(120_000L)
        runCurrent()

        assertEquals(emptyList<Int>(), flushed)
        assertEquals(0, accumulator.pendingCount())
        assertEquals(0, accumulator.drain())

        job.cancel()
    }
}
