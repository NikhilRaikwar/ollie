package ai.ollie.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskStageTest {
    @Test fun mapsVisibleStages() {
        assertEquals(TaskStage.LISTENING, TaskStage.fromState("Connecting voice…"))
        assertEquals(TaskStage.UNDERSTANDING, TaskStage.fromState("Thinking…"))
        assertEquals(TaskStage.ACTING, TaskStage.fromState("Tap the blue ring"))
        assertEquals(TaskStage.WAITING, TaskStage.fromState("Waiting…"))
        assertEquals(TaskStage.FINISHED, TaskStage.fromState("All set"))
        assertEquals(TaskStage.INTERRUPTED, TaskStage.fromState("Stopped"))
        assertNull(TaskStage.fromState("Ready"))
    }
}
