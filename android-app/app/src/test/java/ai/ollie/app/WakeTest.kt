package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class WakeTest {
    @Test fun keepsTheRestOfAPausedCommand() {
        assertTrue(VoiceShortcuts.mayContinue("Open YouTube."))
        assertFalse(VoiceShortcuts.mayContinue("Open YouTube and play Faded."))
        val joined = VoiceShortcuts.join("Open YouTube.", "And play Faded.")
        assertEquals(VoiceShortcuts.Video("Faded", true), VoiceShortcuts.video(joined))
        assertEquals("Stop", VoiceShortcuts.join("Open YouTube.", "Stop"))
        assertEquals("Open YouTube and play Faded", VoiceShortcuts.join("Open YouTube.", "Open YouTube and play Faded"))
    }

    @Test fun onlyMatchingVideosAreEligible() {
        assertTrue(VoiceShortcuts.videoResult("Alan Walker - Faded (Official Video)", "", "Faded song"))
        assertTrue(VoiceShortcuts.videoResult("Faded", "video_title", "Faded"))
        assertFalse(VoiceShortcuts.videoResult("Faded", "search_bar", "Faded"))
        assertFalse(VoiceShortcuts.videoResult("Faded official • Sponsored", "video_card", "Faded"))
        assertFalse(VoiceShortcuts.videoResult("Other music • 19 views", "video_card", "Faded"))
    }
    @Test fun explicitVideoCommandsPreserveQuery() {
        assertEquals(VoiceShortcuts.Video("Faded", true), VoiceShortcuts.video("Open YT and play Faded"))
        assertEquals(VoiceShortcuts.Video("Faded song", true), VoiceShortcuts.video("youtube pe Faded song chala do"))
        assertEquals(VoiceShortcuts.Video("Taarak Mehta", false), VoiceShortcuts.video("Search Taarak Mehta on YouTube"))
        assertNull(VoiceShortcuts.video("Call Shivam and play Faded on YouTube"))
        assertNull(VoiceShortcuts.video("open YouTube"))
    }
    @Test fun wakeRecognizerBacksOffAndStopsCancellingSuccessfulResults() {
        assertEquals(1400L, WakeRetry.delayMs(android.speech.SpeechRecognizer.ERROR_NO_MATCH, 0))
        assertEquals(2400L, WakeRetry.delayMs(android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT, 0))
        assertEquals(1800L, WakeRetry.delayMs(android.speech.SpeechRecognizer.ERROR_NETWORK, 1))
        assertEquals(3600L, WakeRetry.delayMs(android.speech.SpeechRecognizer.ERROR_NETWORK, 2))
        assertNull(WakeRetry.delayMs(android.speech.SpeechRecognizer.ERROR_NETWORK, 3))
    }

    @Test fun onlyExplicitRequestsCanOpenContactReview() {
        assertEquals("Shivam Bhaiya", VoiceShortcuts.contact("Call Shivam Bhaiya on my phone")?.name)
        assertEquals("Shivam", VoiceShortcuts.contact("Shivam ko call karo")?.name)
        assertEquals("शिवम", VoiceShortcuts.contact("शिवम को फोन लगाओ")?.name)
        assertNull(VoiceShortcuts.contact("call Shivam on WhatsApp"))
        assertNull(VoiceShortcuts.contact("don't call Shivam"))
        assertEquals(VoiceShortcuts.ContactRequest("Shivam", "I'm here"), VoiceShortcuts.contact("WhatsApp Shivam saying I'm here"))
        assertEquals(VoiceShortcuts.ContactRequest("Shivam", "kal milte hain"), VoiceShortcuts.contact("WhatsApp pe Shivam ko message karo kal milte hain"))
        assertNull(VoiceShortcuts.contact("WhatsApp Shivam saying send OTP"))
    }

    @Test fun wakeOnlyAtStart() {
        assertEquals("", WakePhrase.command("Hey Ollie!"))
        assertEquals("open Brave", WakePhrase.command("Ollie, open Brave"))
        assertEquals("रुको", WakePhrase.command("ओली रुको"))
        assertNull(WakePhrase.command("tell Ollie to stop"))
        assertNull(WakePhrase.command("Oliver"))
    }
    @Test fun resolveSpokenNames() {
        assertEquals("Brave", LocalIntentRouter.appName("Brave browser"))
        assertEquals("YouTube", LocalIntentRouter.appName("yt"))
        assertNull(LocalIntentRouter.route("open YouTube and play Faded"))
        assertNull(LocalIntentRouter.route("open WhatsApp call Shivam"))
        assertNull(LocalIntentRouter.route("open WhatsApp मैसेज भेजो"))
        assertEquals(CallChannel.WHATSAPP, CallIntentRouter.channel("व्हाट्सएप कॉल करो"))
    }
}
