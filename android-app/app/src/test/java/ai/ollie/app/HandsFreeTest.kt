package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class HandsFreeTest {
    @Test fun partialAndLowConfidenceSpeechNeverActivate() {
        val gate = WakeGate()
        assertNull(gate.accept("Hey Ollie", false, 1f, true, 0))
        assertNull(gate.accept("Hey Ollie, open Camera", true, 0.2f, true, 20))
        assertNull(gate.accept("Hey Ollie", true, Float.NaN, true, 30))
        assertNull(gate.accept("open Camera", true, 1f, false, 100))
        assertNull(gate.accept("Hey Ollie Ollie open Camera", true, 1f, true, 130))
    }

    @Test fun strictWakeRequiresCompletePhraseAndFiltersDuplicateResults() {
        val gate = WakeGate()
        assertNull(gate.accept("Ollie, open Chrome", true, 1f, true, 0))
        assertNull(gate.accept("I said hey Ollie", true, 1f, true, 0))
        assertEquals("open Chrome", gate.accept("Hey, Ollie, open Chrome", true, 0.95f, true, 80))
        assertNull(gate.accept("Hey Ollie open Chrome", true, 1f, true, 800))
        assertEquals("सुनो", gate.accept("हे ऑली सुनो", true, -1f, true, 2400))
    }

    @Test fun shortNameIsOptInAndConfidenceCanBeAbsent() {
        assertEquals("", WakeGate().accept("Ollie", true, null, false, 0))
        assertEquals("open Files", WakeGate().accept("Hey Ollie open Files", true, null, true, 0))
        assertNull(WakeGate().accept("Ollie", true, 0.5f, false, 0))
    }

    @Test fun isolatedPeaksDoNotCountAsSpeech() {
        val detector = SpeechActivity()
        assertFalse(detector.voiced(2800.0, 40))
        assertFalse(detector.voiced(35.0, 40))
        assertFalse(detector.voiced(800.0, 40))
        assertFalse(detector.voiced(740.0, 40))
        assertTrue(detector.voiced(670.0, 40))
        assertFalse(detector.voiced(20.0, 40))
    }

    @Test fun noWakeDuringAudioMediaTasksOrCooldown() {
        assertFalse(WakeGate.mayWake(true, false, false, false, 900, 650))
        assertFalse(WakeGate.mayWake(false, true, false, false, 900, 650))
        assertFalse(WakeGate.mayWake(false, false, true, false, 900, 650))
        assertFalse(WakeGate.mayWake(false, false, false, true, 900, 650))
        assertFalse(WakeGate.mayWake(false, false, false, false, 649, 650))
        assertTrue(WakeGate.mayWake(false, false, false, false, 650, 650))
    }

    @Test fun existingWakeUsersDoNotGetOpenMicFollowUps() {
        assertFalse(WakeGate.followWithoutName(true, true))
        assertFalse(WakeGate.followWithoutName(true, false))
        assertFalse(WakeGate.followWithoutName(false, false))
        assertTrue(WakeGate.followWithoutName(false, true))
    }

    @Test fun feedbackDistinguishesMissingSetupFromAmbiguousTimeout() {
        assertTrue(FeedbackStatus.explain(503, "Feedback is not configured yet.").contains("Not sent"))
        assertTrue(FeedbackStatus.explain(502, "Email provider declined feedback.").contains("declined"))
        assertTrue(FeedbackStatus.explain(502, null).contains("uncertain"))
        assertFalse(FeedbackStatus.explain(503, "private").contains("private"))
    }
}
