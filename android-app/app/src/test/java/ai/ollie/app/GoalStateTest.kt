package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class GoalStateTest {
    @Test fun rollingContext() {
        val memory = Conversation()
        repeat(6) { memory.remember("intent$it", "reply$it", "app$it") }
        assertEquals(4, memory.turns.size)
        assertEquals(Turn("intent2", "reply2", "app2"), memory.turns.first())
        assertEquals("reply5", memory.turns.last().reply)
    }

    @Test fun enforcesStepAndTimeLimits() {
        val state = GoalState("draft", startedAt = 1000)
        repeat(18) { assertTrue(state.takeStep(1001)) }
        assertFalse(state.takeStep(1001))
        assertFalse(GoalState("draft", startedAt = 1000).canStep(61000))
    }

    @Test fun mergesFollowUpOnce() {
        val state = GoalState("draft a mail")
        assertTrue(state.askOnce("to"))
        assertTrue(state.answer("Rahul ko"))
        assertEquals("Rahul", state.slots["to"])
        assertNull(state.awaitingAnswerFor)
        assertFalse(state.askOnce("to"))
    }

    @Test fun verifiesVisibleFieldsAndTracksScreens() {
        val state = GoalState("draft")
        assertFalse(state.verified("subject", "Meeting", "Other"))
        assertTrue(state.verified("subject", "Meeting tomorrow", "Meeting   tomorrow"))
        assertEquals("Meeting tomorrow", state.filledFields["subject"])
        assertFalse(state.rememberScreen("inbox"))
        assertTrue(state.rememberScreen("inbox"))
        assertFalse(state.rememberScreen("compose"))
    }

    @Test fun usesHinglishFollowUp() {
        assertEquals("Kisko mail draft karna hai?", GoalPhrases.text("mail_to", "hi-IN", "casual_hinglish"))
    }
}
