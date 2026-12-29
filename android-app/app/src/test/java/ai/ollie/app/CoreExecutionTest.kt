package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class CoreExecutionTest {
    private val field = IndexedNode("1", "com.whatsapp:id/entry", "Kal milna", hint = "Message",
        editable = true, className = "EditText")
    private val chat = LiveScreen("com.whatsapp", 10, "Sana", false, false, false, listOf(field), false)

    @Test fun banksAndClonesStayPrivate() {
        for (pkg in listOf("net.one97.paytm", "com.phonepe.app", "com.google.android.apps.nbu.paisa.user",
            "in.org.npci.upiapp", "com.sbi.lotusintouch", "com.axis.mobile", "com.snapwork.hdfc",
            "com.csam.icici.bank.imobile", "com.phonepe.app.clone", "com.msf.kbank.mobile")) {
            assertTrue(pkg, ScreenPolicy.banking(pkg))
            assertNull(chat.copy(pkg = pkg).editor())
        }
        for (pkg in listOf("com.whatsapp", "com.instagram.android", "com.google.android.youtube", "com.example.banknotes"))
            assertFalse(pkg, ScreenPolicy.banking(pkg))
    }

    @Test fun enteringShieldCancelsOnceAndNeverResumesAnOldTask() {
        var busy = true
        var stops = 0
        Shield.changed = { if (it) { busy = false; stops++ } }
        try {
            Shield.update(true)
            Shield.update(true)
            Shield.update(false)
            assertFalse(busy)
            assertEquals(1, stops)
        } finally { Shield.changed = null; Shield.update(false) }
    }

    @Test fun protectedFieldsCannotBeTargets() {
        for (metadata in listOf("upi_pin", "one-time password", "otpInput", "Passcode", "verification_code",
            "enterPin", "CVV", "ओटीपी", "passwordField")) {
            assertTrue(metadata, ScreenPolicy.protectedField(false, 1, metadata))
            assertNull(chat.copy(editors = listOf(field.copy(hint = metadata))).editor())
        }
        for (input in listOf(0x81, 0x91, 0xe1, 0x12)) assertTrue(ScreenPolicy.protectedField(false, input, ""))
        assertTrue(ScreenPolicy.protectedField(true, 0, ""))
        assertTrue(ScreenPolicy.privateWindow("app.PaymentActivity"))
        assertTrue(ScreenPolicy.readableWindow("com.whatsapp.Conversation", false))
        assertFalse(ScreenPolicy.readableWindow("com.whatsapp.PasswordActivity", false))
        assertFalse(ScreenPolicy.readableWindow("com.whatsapp.Conversation", true))
        assertFalse(ScreenPolicy.protectedField(false, 1, "message_spinner"))
    }

    @Test fun duplicateAppPromptIsNotTheLauncherOrNormalChat() {
        assertTrue(ScreenPolicy.chooser("com.vivo.doubleinstance", "", emptyList()))
        assertTrue(ScreenPolicy.chooser("com.iqoo.system", "", listOf("WhatsApp", "WhatsApp (clone)")))
        assertTrue(ScreenPolicy.chooser("android", "android.app.ResolverActivity", emptyList()))
        assertTrue(ScreenPolicy.chooser("com.android.intentresolver", "", listOf("Open with")))
        assertFalse(ScreenPolicy.chooser("com.android.launcher3", "", listOf("WhatsApp", "WhatsApp")))
        assertFalse(ScreenPolicy.chooser("com.whatsapp", "", listOf("WhatsApp", "WhatsApp")))
    }

    @Test fun pickerOnlyResumesAfterOriginalAppIsReady() {
        val screens = listOf(chat.copy(pkg = "android", chooser = true), chat.copy(pkg = "com.instagram.android"),
            chat.copy(loading = true), chat.copy(dialog = true), chat)
        assertEquals(listOf(LaunchState.CHOOSE, LaunchState.WAIT, LaunchState.WAIT, LaunchState.WAIT, LaunchState.READY),
            screens.map { Execution.launch(it, "com.whatsapp") })
    }

    @Test fun editorSelectionRejectsAmbiguityAndHonoursFocus() {
        val other = field.copy(id = "2", resourceId = "other", hint = "Text")
        assertEquals(field, chat.copy(editors = listOf(other, field)).editor())
        assertEquals("2", chat.copy(editors = listOf(other.copy(focused = true), field)).editor()?.id)
        assertNull(chat.copy(editors = listOf(field, field.copy(id = "3"))).editor())
        assertNull(chat.copy(chooser = true).editor())
        assertNull(chat.copy(dialog = true).editor())
    }

    @Test fun asynchronousRewriteIsBoundToWindowChatAndOriginalDraft() {
        val target = DraftTarget(chat, field)
        assertNotNull(target.match(chat.copy(keyboard = true)))
        assertNull(target.match(chat.copy(window = 11)))
        assertNull(target.match(chat.copy(title = "Ankit")))
        assertNull(target.match(chat.copy(pkg = "com.instagram.android")))
        val edited = chat.copy(editors = listOf(field.copy(text = "newer")))
        assertNull(target.match(edited))
        assertNotNull(target.match(edited, "newer"))
    }

    @Test fun dictationKeepsPunctuationAndHasNoSendAction() {
        assertEquals("Hello!", DraftEdit.parse("likh de ki Hello!")?.literal)
        assertEquals("कल मिलना", DraftEdit.parse("यहाँ लिख दो कल मिलना")?.literal)
        assertEquals("meet at 5", DraftEdit.parse("type meet at 5")?.literal)
        assertEquals("hi", DraftEdit.parse("type kar de hi")?.literal)
        assertNull(DraftEdit.parse("send it"))
        assertNull(DraftEdit.parse("write an email to Ravi"))
        assertTrue(ScreenPolicy.isSend("com.whatsapp:id/send"))
        assertTrue(ScreenPolicy.isSend("send_button"))
        assertTrue(ScreenPolicy.isSend("chatSendIcon"))
        assertTrue(ScreenPolicy.isSend("भेजें"))
    }

    @Test fun editsAreExplicit() {
        assertTrue(DraftEdit.parse("English me kar de")!!.rewrite!!.contains("English"))
        assertTrue(DraftEdit.parse("thoda professional bana de")!!.rewrite!!.contains("professional"))
        assertTrue(DraftEdit.parse("short kar de")!!.rewrite!!.contains("Shorten"))
        assertNull(DraftEdit.parse("open YouTube shorts"))
        assertEquals("kal milte hain", DraftEdit.parse("message likh do kal milte hain")?.literal)
        assertNull(DraftEdit.parse("write a message to Shivam"))
        assertTrue(DraftEdit.needsMessageText("msg likhne bola"))
        assertTrue(DraftEdit.needsMessageText("write a message"))
        assertEquals("kal milte hain", DraftEdit.response("kal milte hain", true)?.literal)
        assertNull(DraftEdit.response("open YouTube", false))
    }

    @Test fun keyboardDismissalRequiresARealObstruction() {
        val keyboard = chat.copy(keyboard = true)
        assertTrue(Execution.canDismissKeyboard(keyboard, true, false))
        assertFalse(Execution.canDismissKeyboard(chat, true, false))
        assertFalse(Execution.canDismissKeyboard(keyboard, false, false))
        assertFalse(Execution.canDismissKeyboard(keyboard, true, true))
        assertFalse(Execution.canDismissKeyboard(keyboard.copy(dialog = true), true, false))
    }

    @Test fun playerIsDistinctFromOpeningYoutubeOrAMiniPlayer() {
        val youtube = "com.google.android.youtube"
        val player = IndexedNode("1", "$youtube:id/player_view")
        assertTrue(Execution.youtubePlayer(youtube, listOf(player)))
        assertFalse(Execution.youtubePlayer("com.whatsapp", listOf(player)))
        assertFalse(Execution.youtubePlayer(youtube, listOf(player.copy(resourceId = "miniplayer_view"))))
        assertFalse(Execution.youtubePlayer(youtube, listOf(player.copy(resourceId = "video_thumbnail"))))
    }

    @Test fun compoundGoalsNeverFinishOnAppLaunch() {
        assertTrue(Execution.moreThanLaunch("Open YouTube and play Faded"))
        assertTrue(Execution.moreThanLaunch("Files me Aadhaar search karo"))
        assertTrue(Execution.moreThanLaunch("WhatsApp खोलो और लिखो"))
        assertFalse(Execution.moreThanLaunch("Open WhatsApp"))
    }
}
