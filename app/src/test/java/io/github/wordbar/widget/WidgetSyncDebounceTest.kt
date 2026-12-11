package io.github.wordbar.widget

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetSyncDebounceTest {

    @Test
    fun rapidRequestsCoalesceIntoSingleSyncAfterDebounceWindow() = runTest {
        var executions = 0
        val bridge = DebouncedWidgetSyncBridge(
            scope = this,
            debounceMs = 150L,
            performSync = { executions++ },
        )

        repeat(5) {
            bridge.requestSync()
            advanceTimeBy(40L)
        }
        assertEquals(0, executions)

        advanceTimeBy(160L)
        advanceUntilIdle()
        assertEquals(1, executions)

        // Subsequent isolated trigger fires a second sync cleanly
        bridge.requestSync()
        advanceTimeBy(200L)
        advanceUntilIdle()
        assertEquals(2, executions)
    }

    @Test
    fun nonUrgentAutoCycleSyncsAreThrottledWhileUrgentRunsImmediately() = runTest {
        var executions = 0
        val bridge = DebouncedWidgetSyncBridge(
            scope = this,
            debounceMs = 150L,
            backgroundThrottleMs = 30_000L,
            clockMillis = { testScheduler.currentTime },
            performSync = { executions++ },
        )

        // First non-urgent sync executes after debounce because no prior sync happened
        bridge.requestSync(urgent = false)
        advanceTimeBy(200L)
        assertEquals(1, executions)

        // Second non-urgent sync 5s later is throttled until 30s window elapses
        advanceTimeBy(5_000L)
        bridge.requestSync(urgent = false)
        advanceTimeBy(5_000L)
        assertEquals(1, executions)

        // Urgent user action preempts throttle and fires after 150ms
        bridge.requestSync(urgent = true)
        advanceTimeBy(200L)
        assertEquals(2, executions)
    }
}
