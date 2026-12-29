package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class SpokenContactTest {
    @Test fun crossScriptSuggestionsRequireReview() {
        assertTrue(SpokenContact.rank("शिवम", "Shivam Soni") > 0)
        assertTrue(SpokenContact.rank("निखिल भैया जी", "Nikhil Bhaiya Ji ❤️") > 0)
        assertTrue(SpokenContact.rank("आयुष मिष्ठान", "Ayush Misthaan") > 0)
        assertEquals(0, SpokenContact.rank("भैया जी", "Nikhil Bhaiya Ji"))
        assertEquals(0, SpokenContact.rank("Shivam Kumar", "Shivam Soni"))
    }
}
