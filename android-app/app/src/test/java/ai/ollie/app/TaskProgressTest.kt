package ai.ollie.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskProgressTest {
    @Test fun repeatedActionsHaveTheSameKey() {
        assertEquals(TaskProgress.actionKey("tap", "Search", "null"), TaskProgress.actionKey(" TAP ", " search ", ""))
    }

    @Test fun repeatedOrBlankRepliesAreSilent() {
        assertFalse(TaskProgress.shouldSpeak(" Opening Gmail! ", "Opening Gmail!"))
        assertFalse(TaskProgress.shouldSpeak("  ", ""))
        assertTrue(TaskProgress.shouldSpeak("All set!", "Opening Gmail!"))
    }
}
