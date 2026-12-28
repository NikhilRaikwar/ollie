package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class OllieOptionsTest {
    @Test fun supportedLanguageOverridesOnlyTheReply() {
        val spoken = "hi-IN" to "casual_hinglish"
        assertEquals(spoken, VoiceOptions.reply("auto", spoken))
        assertEquals(spoken, VoiceOptions.reply("invalid", spoken))
        assertEquals("en-IN" to "english_indian", VoiceOptions.reply("en-IN", spoken))
        assertEquals("ta-IN" to "polite_regional", VoiceOptions.reply("ta-IN", spoken))
        assertEquals("hi-IN" to "warm_hindi", VoiceOptions.reply("hi-IN", spoken))
    }

    @Test fun onlyNewStableVersionsTriggerUpdates() {
        assertTrue(AppUpdates.newer("v1.10.0", "1.9.9"))
        assertTrue(AppUpdates.newer("v1.1.1", "1.1.0"))
        assertFalse(AppUpdates.newer("v1.0.1", "1.1.0"))
        assertFalse(AppUpdates.newer("v1.1.0-beta", "1.0.1"))
        assertFalse(AppUpdates.newer("v1.1.0", "1.1.0"))
        assertEquals("https://github.com/NikhilRaikwar/ollie/releases/download/v1.2.0/ollie.apk", AppUpdates.download("v1.2.0"))
        assertTrue(runCatching { AppUpdates.download("../somewhere") }.isFailure)
    }

    @Test fun detectBankAndPaymentActivitiesWithoutBlockingOrdinaryChat() {
        assertTrue(ScreenPolicy.paymentScreen("net.one97.paytm", "MainActivity"))
        assertTrue(ScreenPolicy.paymentScreen("com.whatsapp", "PaymentActivity"))
        assertTrue(ScreenPolicy.paymentScreen("com.example", "CheckoutActivity"))
        assertFalse(ScreenPolicy.paymentScreen("com.whatsapp", "ConversationActivity"))
        assertFalse(ScreenPolicy.paymentScreen("com.example", "PlaybackActivity"))
    }

    @Test fun wakeRequiresAnExplicitPrefix() {
        assertEquals("open Files", WakePhrase.command("Hey Ollie, open Files"))
        assertEquals("सुनो", WakePhrase.command("ऑल्ली सुनो"))
        assertEquals("", WakePhrase.command("ஓலி"))
        assertNull(WakePhrase.command("I was telling Ollie something"))
    }
}
