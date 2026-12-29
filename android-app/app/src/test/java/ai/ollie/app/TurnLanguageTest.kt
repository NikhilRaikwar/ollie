package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class TurnLanguageTest {
    @Test fun everyLanguageHasGuidanceAndConfirmation() {
        assertEquals(10, TurnLanguage.languages.size)
        TurnLanguage.languages.forEach { (code, words) ->
            assertNotEquals(TurnLanguage.forCode("en-IN").retry, words.retry)
            assertTrue(words.call.isNotBlank() && words.approve.isNotBlank())
            assertEquals("WhatsApp", TurnLanguage.regionalLaunch(words.whatsapp + " " + words.open))
            assertTrue(GoalPhrases.guidance("tap", "Search", code, "natural").isNotBlank())
        }
    }
    @Test fun switchingLanguageWithGuidance() {
        assertEquals("en-IN", LocalIntentRouter.languageStyle("Show me", "en-IN").first)
        assertEquals("mr-IN", LocalIntentRouter.languageStyle("आधार शोधा", "unknown").first)
        assertEquals("kn-IN", LocalIntentRouter.languageStyle("ಹುಡುಕಿ", "unknown").first)
    }
}
