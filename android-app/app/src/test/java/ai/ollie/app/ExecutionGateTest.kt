package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class ExecutionGateTest {
    @Test fun staleNetworkCallbacksAreDropped() {
        val epochs = RequestEpoch()
        val old = epochs.current()
        epochs.stop()
        assertFalse(epochs.accepts(old))
        assertTrue(epochs.accepts(epochs.current()))
    }
    @Test fun intermediateSuccessIsNotGoalSuccess() {
        assertFalse(TaskProgress.complete(false, true, false))
        assertFalse(TaskProgress.complete(false, false, true))
        assertTrue(TaskProgress.complete(false, true, true))
    }
}
