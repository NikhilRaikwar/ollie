package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class ChatMemoryTest {
    @Test fun contextualReplyDoesNotStealNamedRequests() {
        assertEquals("", DraftEdit.replyHere("isko reply kar do"))
        assertEquals("kal milte hain", DraftEdit.replyHere("reply karo ki kal milte hain"))
        assertEquals("ठीक है", DraftEdit.replyHere("इसको जवाब दो कि ठीक है"))
        assertNull(DraftEdit.replyHere("message Ravi saying hello"))
        assertNull(DraftEdit.replyHere("reply to another chat"))
    }
    @Test fun channelAndRecipientOrderAndRewrite() {
        val request = VoiceShortcuts.ContactRequest("Ravi", "kal aana")
        assertEquals(request, VoiceShortcuts.currentChatMessage("Hey Ollie, Ravi ko WhatsApp par likho kal aana"))
        assertEquals(request, VoiceShortcuts.currentChatMessage("WhatsApp pe Ravi ko likh do kal aana"))
        assertTrue(VoiceShortcuts.whatsappDraftIntent("Ravi ko WhatsApp par likh"))
        assertFalse(VoiceShortcuts.whatsappDraftIntent("WhatsApp profile photo step by step dikhao"))
        assertTrue(DraftEdit.parse("Hindi mein likho")!!.rewrite!!.contains("Hindi"))
        assertTrue(DraftEdit.parse("make it more polite")!!.rewrite!!.contains("polite"))
    }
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
        val professional = DraftEdit.parse("make it professional")!!
        assertNotNull(professional.rewrite)
        assertTrue(professional.shouldApplyLocally(showMe = true, currentChatComposer = true))
        assertFalse(professional.shouldApplyLocally(showMe = true, currentChatComposer = false))
        assertTrue(professional.shouldApplyLocally(showMe = false, currentChatComposer = false))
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
    @Test fun aMatchingVisibleChatCanBeUsedWithoutContactLookup() {
        assertTrue(ChatMemory.matchesChatTitle("Sumit", "Sumit bhai"))
        assertTrue(ChatMemory.matchesChatTitle("Sumit Bhaiya", "sumit"))
        assertFalse(ChatMemory.matchesChatTitle("Sumit Sharma", "Sumit bhai"))
        assertFalse(ChatMemory.matchesChatTitle("", "Sumit"))
        assertEquals(VoiceShortcuts.ContactRequest("Sumit bhai", null), VoiceShortcuts.currentChatMessage("Sumit bhai ko msg kr"))
        assertEquals(VoiceShortcuts.ContactRequest("Sumit bhai", "kal milte hain"),
            VoiceShortcuts.currentChatMessage("Sumit bhai ko msg kar de kal milte hain"))
        assertNull(VoiceShortcuts.currentChatMessage("Call Sumit bhai"))
        assertTrue(ChatPrompt.exactMessage("hi-IN", "natural").contains("Send नहीं दबाऊँगा"))
        assertTrue(ChatPrompt.exactMessage("ta-IN", "natural").contains("Send-ஐ"))
        assertTrue(ChatPrompt.exactMessage("en-IN", "natural").contains("leave Send to you"))
    }
    @Test fun onlyAnIdentifiedCurrentChatComposerCanReceiveATypedDraft() {
        val composer = IndexedNode("1", "com.whatsapp:id/entry", hint = "Message", editable = true, className = "EditText")
        val current = chat.copy(editors = listOf(composer))
        assertTrue(ChatMemory.safeDraftTarget(current, composer, null))
        val focusedComposer = composer.copy(focused = true)
        assertTrue(ChatMemory.safeDraftTarget(current.copy(title = "", keyboard = true, editors = listOf(focusedComposer)), focusedComposer, null))
        assertFalse(ChatMemory.safeDraftTarget(current.copy(title = ""), composer, null))
        assertFalse(ChatMemory.safeDraftTarget(current, composer.copy(resourceId = "search", hint = "Search"), null))
        val staleOrigin = DraftTarget(current, composer)
        assertFalse(ChatMemory.safeDraftTarget(current.copy(title = "Another chat"), composer, staleOrigin))
    }
}
