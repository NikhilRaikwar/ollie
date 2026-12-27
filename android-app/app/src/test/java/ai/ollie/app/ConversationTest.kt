package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class ConversationTest {
    @Test fun echoGuardAndSilence() {
        val window = FollowUp()
        window.finished(100)
        assertFalse(window.listening(499, true))
        assertTrue(window.listening(500, true))
        assertTrue(window.listening(8499, true))
        assertFalse(window.listening(8500, true))
    }

    @Test fun callStopAndBargeIn() {
        val window = FollowUp()
        window.finished(0)
        assertFalse(window.listening(450, false))
        window.clear()
        assertFalse(window.listening(450, true))
        listOf("stop", "bas", "band karo", "cancel", "that's all").forEach { assertTrue(window.stop(it)) }
        assertFalse(window.stop("wifi band karo"))
    }

    @Test fun manualActions() {
        assertTrue(Guard.blocked("Pay now"))
        assertTrue(Guard.blocked("Delete file"))
        assertTrue(Guard.confirm("Voice call"))
        assertTrue(Guard.confirm("send_button"))
    }
}
