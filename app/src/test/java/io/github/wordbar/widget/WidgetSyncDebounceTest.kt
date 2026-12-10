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
}
