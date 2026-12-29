package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class PlannerScreenTest {
    private val nodes = listOf(IndexedNode("1", text = "private draft", editable = true),
        IndexedNode("2", text = "OTP 948523", clickable = true), IndexedNode("3", text = "Search", clickable = true),
        IndexedNode("4", text = "Unrelated person", clickable = true), IndexedNode("5", hint = "password", editable = true),
        IndexedNode("6", text = "New chat", clickable = true), IndexedNode("7", text = "Compose", description = "Compose", clickable = true))

    @Test fun onlyControlsLeaveChat() {
        val items = PlannerScreen.select("com.whatsapp", nodes, "Find Shivam")
        assertEquals(listOf("1", "3"), items.map { it.id })
        assertEquals("", items.first().text)
    }

    @Test fun bankingAndCodesArePrivate() {
        assertTrue(PlannerScreen.select("net.one97.paytm", nodes, "Read this screen aloud").isEmpty())
        assertFalse(PlannerScreen.safe("६ ५ ४ ३ २ १"))
    }

    @Test fun chatDraftDoesNotExposeNewConversationControlsUnlessAsked() {
        val draft = PlannerScreen.select("com.whatsapp", nodes, "Write a message to Shivam")
        assertFalse(draft.any { it.id == "6" || it.id == "7" })
        val newChat = PlannerScreen.select("com.whatsapp", nodes, "Start a new chat with Shivam")
        assertTrue(newChat.any { it.id == "6" })
    }
}
