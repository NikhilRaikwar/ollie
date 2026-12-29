package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class ReleaseGateTest {
    @Test fun buildUsesTheExpectedBackendForItsVariant() {
        val local = "http://127.0.0.1:8000"
        val production = "https://ollie-backend-7bou.onrender.com"
        if (BuildConfig.BUILD_TYPE == "release") {
            assertNotEquals(local, BuildConfig.OLLIE_BACKEND_BASE_URL)
            assertFalse(BuildConfig.OLLIE_BACKEND_BASE_URL.startsWith("http://127.0.0.1"))
            assertFalse(BuildConfig.OLLIE_BACKEND_BASE_URL.startsWith("http://localhost"))
            if (!BuildConfig.OLLIE_BACKEND_URL_OVERRIDDEN) {
                assertEquals(production, BuildConfig.OLLIE_BACKEND_BASE_URL)
            }
        } else if (!BuildConfig.OLLIE_BACKEND_URL_OVERRIDDEN) {
            assertEquals(local, BuildConfig.OLLIE_BACKEND_BASE_URL)
        }
    }

    @Test fun conversationTimeoutAndCallSuppression() {
        assertFalse(TurnTiming.expired(true, 7999))
        assertTrue(TurnTiming.expired(true, 8000))
        val follow = FollowUp()
        follow.finished(50)
        assertFalse(follow.listening(449, true))
        assertFalse(follow.listening(800, false))
        follow.clear()
        assertFalse(follow.listening(801, true))
    }

    @Test fun searchMetadataSurvivesRedactionWithoutContents() {
        val editor = IndexedNode("edit", description = "ಹುಡುಕಿ", text = "old query", editable = true)
        val node = PlannerScreen.select("com.google.android.apps.nbu.files", listOf(editor), "Find a file").single()
        assertEquals("ಹುಡುಕಿ", node.hint)
        assertNotNull(NodeMatching.resolve(listOf(editor), node.id, node.hint, editable = true))
        assertTrue(node.text.isEmpty() && node.description.isEmpty())
        assertTrue(ScreenPolicy.protectedLabel("ಪಾಸ್‌ವರ್ಡ್"))
    }

    @Test fun clearForgetsContactAndGoalTogether() {
        val conversation = Conversation()
        conversation.remember("Open WhatsApp", "Ready", "com.whatsapp")
        conversation.chat.review(VoiceShortcuts.ContactRequest("Shivam", "hello"), 100)
        conversation.clear()
        assertTrue(conversation.turns.isEmpty())
        assertNull(conversation.chat.correction("dusre Shivam ko", 110))
    }
}
