package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class SessionBoundaryTest {
    @Test fun inactivityExpiresConversationAndRecipient() {
        var clock = 100L
        val memory = Conversation { clock }
        memory.remember("open chat", "ready", "com.whatsapp")
        memory.chat.review(VoiceShortcuts.ContactRequest("Shivam", ""), clock)
        clock += 59999
        memory.expire()
        assertEquals(1, memory.turns.size)
        clock++
        memory.expire()
        assertTrue(memory.turns.isEmpty())
        assertNull(memory.chat.request)
    }

    @Test fun protectedTurnsAreNeverReused() {
        val memory = Conversation()
        memory.remember("OTP 129384", "hello", "com.whatsapp")
        assertTrue(memory.turns.isEmpty())
    }
}
