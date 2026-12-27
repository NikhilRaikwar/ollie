package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class UniversalFlowTest {
    @Test fun normalizesOnlyKnownSpokenDomains() {
        assertEquals("a@gmail.com", EmailAddress.normalize("a@gmailcom"))
        assertEquals("a@yahoo.com", EmailAddress.normalize("a@yahoocom"))
        assertEquals("a@outlook.com", EmailAddress.normalize("a@outlookcom"))
        assertNull(EmailAddress.normalize("a@unknowncom"))
        assertNull(EmailAddress.fromText("a@gmailcom or b@gmailcom"))
    }
    @Test fun emailFollowUpCannotBecomeAnotherApp() {
        val state = GoalState("Gmail kholo aur mail draft karo", intent = "draft_email", targetApp = "Gmail")
        assertTrue(state.askOnce("to"))
        assertTrue(state.answer("raikwarsummit19@gmailcom"))
        assertEquals("raikwarsummit19@gmail.com", state.slots["to"])
        assertEquals("Gmail", state.targetApp)
        assertFalse(UniversalCommands.isNewCommand("raikwarsummit19@gmailcom"))
        assertFalse(UniversalCommands.isNewCommand("rahul@whatsapp.com"))
    }
    @Test fun wifiRequiresMatchingStateAndControl() {
        assertEquals(true, UniversalCommands.wifiDesired("wifi on karo"))
        assertEquals(false, UniversalCommands.wifiDesired("turn off Wi-Fi"))
        assertNull(UniversalCommands.wifiDesired("show wifi password"))
        val wifi = IndexedNode("n1", description = "Use Wi-Fi", checkable = true, checked = false)
        val sound = IndexedNode("n2", description = "Sound", checkable = true, checked = false)
        assertEquals("n1", WifiSelection.select(listOf(wifi, sound))?.id)
        assertTrue(WifiSelection.shouldToggle(true, false, false))
        assertFalse(WifiSelection.shouldToggle(true, true, false))
        assertFalse(NodeMatching.verifiedToggle(true, true, false))
        assertTrue(NodeMatching.verifiedToggle(true, true, true))
    }
    @Test fun indexDoesNotGuessFromBoundsOrPartialLabels() {
        val nodes = listOf(IndexedNode("n1", text = "Today", clickable = true),
            IndexedNode("n2", hint = "To", editable = true), IndexedNode("n3", text = "To", clickable = true))
        assertEquals("n2", NodeMatching.resolve(nodes, "n2", "To", editable = true)?.id)
        assertNull(NodeMatching.resolve(nodes, "missing", "To"))
        assertNull(NodeMatching.resolve(nodes, null, "To"))
        assertNull(NodeMatching.resolve(nodes, null, "Tod"))
        assertTrue(NodeMatching.verifiedType("Hello", "Hello"))
        assertFalse(NodeMatching.verifiedType("Hello", "Hello world"))
    }
    @Test fun draftFieldsAreRoleBased() {
        val nodes = listOf(IndexedNode("a", hint = "To", editable = true),
            IndexedNode("b", hint = "Subject", editable = true), IndexedNode("c", resourceId = "compose_body", editable = true))
        assertEquals("a", DraftFields.select(nodes, DraftField.RECIPIENT)?.id)
        assertEquals("b", DraftFields.select(nodes, DraftField.SUBJECT)?.id)
        assertEquals("c", DraftFields.select(nodes, DraftField.BODY)?.id)
    }
    @Test fun explicitAppMentionIgnoresEmailNouns() {
        assertEquals("Gmail", UniversalCommands.appMention("Gmail kholo aur mail draft karo", listOf("Gmail", "Mail")))
        assertNull(UniversalCommands.appMention("email draft karo", listOf("Email")))
        assertFalse(UniversalCommands.isEmailDraft("WhatsApp pe Rahul ko message draft karo"))
        assertTrue(UniversalCommands.isEmailDraft("Gmail mein a@gmailcom draft karo", true))
        val state = GoalState("Gmail draft", intent = "draft_email", targetApp = "Gmail", targetPackage = "mail.package")
        state.askOnce("to")
        assertTrue(state.answer("a@gmailcom"))
        assertEquals("mail.package", state.targetPackage)
    }
    @Test fun settingsRoutesAreSpecific() {
        assertEquals(SettingsPage.BLUETOOTH, PlatformSettings.page("open bluetooth settings"))
        assertEquals(SettingsPage.DISPLAY, PlatformSettings.page("display settings kholo"))
        assertEquals(SettingsPage.SOUND, PlatformSettings.page("settings mein sound kholo"))
        assertNull(PlatformSettings.page("wifi on karo"))
        assertNull(PlatformSettings.page("turn sound off"))
    }
}
