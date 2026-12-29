package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class PlannerScreenTest {
    private val nodes = listOf(IndexedNode("1", text = "private draft", editable = true),
        IndexedNode("2", text = "OTP 948523", clickable = true), IndexedNode("3", text = "Search", clickable = true),
        IndexedNode("4", text = "Unrelated person", clickable = true), IndexedNode("5", hint = "password", editable = true))

    @Test fun onlyControlsLeaveChat() {
        val items = PlannerScreen.select("com.whatsapp", nodes, "Find Shivam")
        assertEquals(listOf("1", "3"), items.map { it.id })
        assertEquals("", items.first().text)
    }

    @Test fun bankingAndCodesArePrivate() {
        assertTrue(PlannerScreen.select("net.one97.paytm", nodes, "Read this screen aloud").isEmpty())
        assertFalse(PlannerScreen.safe("६ ५ ४ ३ २ १"))
    }
}
