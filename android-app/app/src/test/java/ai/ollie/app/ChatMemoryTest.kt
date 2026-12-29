package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class ChatMemoryTest {
    private val chat = LiveScreen("com.whatsapp", 4, "Shivam", false, false, false, emptyList(), false)
    @Test fun draftEditsStayInOneChat() {
        val memory = ChatMemory()
        memory.pin(chat, "hello", 10)
        assertTrue(memory.allows(chat, "hello", 20))
        assertFalse(memory.allows(chat.copy(title = ""), "hello", 20))
        assertFalse(memory.allows(chat.copy(title = "Someone else"), "hello", 20))
        assertFalse(memory.allows(chat, "changed", 20))
        assertFalse(memory.allows(chat, "hello", 70000))
        assertNotNull(DraftEdit.parse("English mein kar do"))
        assertNotNull(DraftEdit.parse("Thoda professional bana do"))
    }
    @Test fun correctionRetainsRequestButNeedsReview() {
        val memory = ChatMemory()
        memory.review(VoiceShortcuts.ContactRequest("Shivam", "hello"), 0)
        val correction = memory.correction("Nahi, dusre Shivam ko", 100)
        assertEquals("Shivam", correction?.name)
        assertEquals("hello", correction?.draft)
        assertTrue("shivam" in ChatMemory.candidates("Sheevam"))
        assertEquals("Shivam bhaiya", ChatMemory.openChat("Shivam bhaiya ki chat kholo")?.name)
        memory.clear()
        assertNull(memory.correction("dusre Shivam ko", 101))
    }
    @Test fun duplicateNamesRequireNumberEvidence() {
        val person = ContactActions.Match("Shivam", "+919876543210")
        assertFalse(ChatMemory.matches("Shivam", person, false))
        assertTrue(ChatMemory.matches("98765 43210", person, false))
        assertFalse(ChatMemory.matches("Shivam Kumar", person, true))
    }
}
