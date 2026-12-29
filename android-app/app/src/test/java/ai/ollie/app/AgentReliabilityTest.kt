package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class AgentReliabilityTest {
    private val before = LiveScreen("app", 1, "Home", false, false, false, emptyList(), false)
    private fun page(address: String) = listOf(IndexedNode("url", "browser:id/url_bar", address))

    @Test fun requireActualUrlAndExactSearch() {
        val expected = "https://nikhilraikwar.me/demo"
        assertTrue(Outcome.browser(page("nikhilraikwar.me/demo/"), "open_url", expected, ""))
        assertFalse(Outcome.browser(page("nikhilraikwar.me.example.com/demo"), "open_url", expected, ""))
        assertFalse(Outcome.browser(page("nikhilraikwar.me"), "open_url", expected, ""))
        assertFalse(Outcome.browser(page("https://google.com/search?q=another"), "web_search", "", "Ollie"))
        assertTrue(Outcome.browser(page("https://google.com/search?q=Ollie+app"), "web_search", "", "Ollie app"))
        assertFalse(Outcome.browser(listOf(IndexedNode("title", "ad", expected)), "open_url", expected, ""))
    }

    @Test fun downloadsTabCanFinishButAnotherAppCannot() {
        assertTrue(Outcome.requestedTab("Open the Downloads tab", "Downloads"))
        assertFalse(Outcome.requestedTab("Open Downloads and find a PDF", "Downloads"))
        val after = before.copy(title = "Downloads")
        assertTrue(Outcome.reached("Downloads", before, after, emptyList()))
        assertFalse(Outcome.reached("Downloads", before, after.copy(pkg = "other"), emptyList()))
        assertFalse(Outcome.reached("Downloads", before, before.copy(keyboard = true), emptyList()))
        assertTrue(Outcome.reached("Downloads", before, before, listOf(IndexedNode("1", text="Downloads", selected=true))))
    }

    @Test fun fileViewerMustProveRequestedDocument() {
        val viewer = before.copy(pkg = "reader", title = "report.pdf")
        assertTrue(Outcome.reached("report.pdf", before, viewer, emptyList()))
        assertFalse(Outcome.reached("report.pdf", before, viewer.copy(title = "report2.pdf"), emptyList()))
        assertFalse(Outcome.reached("report.pdf", before, viewer.copy(chooser=true), emptyList()))
        assertFalse(Outcome.reached("report.pdf", before, viewer.copy(pkg="com.phonepe.app"), emptyList()))
    }

    @Test fun oldServerFileResultMustMatchVerifiedQuery() {
        assertTrue(Outcome.searchedDocument("Aadhaar_Card.pdf", "aadhaar"))
        assertTrue(Outcome.searchedDocument("Report.pdf", "report.pdf"))
        assertFalse(Outcome.searchedDocument("Report_2.pdf", "report.pdf"))
        assertFalse(Outcome.searchedDocument("Report.pdf", "port"))
        assertFalse(Outcome.searchedDocument("Report.pdf", ""))
    }

    @Test fun nativeSettingsLabels() {
        fun toggle(title: String) = IndexedNode("s", text = title, checkable = true)
        assertNotNull(BluetoothSelection.select(listOf(toggle("ബ്ലൂടൂത്ത്"))))
        assertNotNull(WifiSelection.select(listOf(toggle("வைஃபை"))))
        assertNull(BluetoothSelection.select(listOf(toggle("ಬ್ಲೂಟೂತ್"), toggle("Bluetooth"))))
    }

    @Test fun playerMustMatchFullQuery() {
        assertFalse(VoiceShortcuts.videoResult("Alan Walker Unfaded", "video_title", "Alan Walker Faded"))
        assertFalse(VoiceShortcuts.videoResult("Alan Walker Alone", "video_title", "Alan Walker Faded"))
        assertTrue(VoiceShortcuts.videoResult("Alan Walker Faded", "video_title", "Alan Walker Faded"))
    }

    @Test fun followUpsBoundToAppAndTime() {
        var now = 100L
        val conversation = Conversation { now }
        val yt = "com.google.android.youtube"
        conversation.remember("Search Faded on YouTube", "Results", yt)
        assertEquals("YouTube play Faded", conversation.resolve("play it", yt))
        assertEquals("play it", conversation.resolve("play it", "com.whatsapp"))
        now += 61000
        assertEquals("play it", conversation.resolve("play it", yt))
    }

    @Test fun changesNeverContainTitleOrMessage() {
        val changes = PlannerScreen.changes(before, before.copy(keyboard=true, title="Sensitive name"))
        assertEquals(listOf("title", "keyboard"), changes)
    }

    @Test fun floatingBubbleDoesNotCoverOllieOrBankingScreens() {
        assertFalse(OverlayVisibility.shown(true, false))
        assertFalse(OverlayVisibility.shown(false, true))
        assertTrue(OverlayVisibility.shown(false, false))
    }

    @Test fun neverAcceptWakeDuringReview() {
        assertFalse(WakeGate.canInterrupt(true, true, false))
        assertFalse(WakeGate.canInterrupt(true, false, true))
        assertTrue(WakeGate.canInterrupt(true, false, false))
        assertEquals("play Faded on YouTube", VoiceShortcuts.join("play Faded", "Faded on YouTube"))
    }

    @Test fun regionalRecoveryAndDraftCommands() {
        for (language in TurnLanguage.languages.keys) {
            assertNotEquals("Chat opened.", TurnFeedback.opened(language))
            assertNotEquals("Check the screen and try again.", TurnFeedback.recover(language,"Check the chat"))
        }
        assertNotNull(DraftEdit.parse("ചുരുക്കൂ")?.rewrite)
        assertEquals("नमस्कार", DraftEdit.parse("लिहा नमस्कार")?.literal)
        assertEquals(false, UniversalCommands.wifiDesired("ವೈಫೈ ಆಫ್ ಮಾಡಿ"))
        assertEquals(true, UniversalCommands.bluetoothDesired("ബ്ലൂടൂത്ത് ഓൺ ചെയ്യൂ"))
    }
}
