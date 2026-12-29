package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class ResultEvidenceTest {
    @Test fun playerNeedsRequestedTrackAndPlaybackEvidence() {
        val pkg = "com.google.android.youtube"
        val nodes = listOf(IndexedNode("1", "player_view"), IndexedNode("2", "watch_title", "Alan Walker - Faded"))
        assertFalse(Execution.playing(pkg, nodes, "Faded", false))
        assertFalse(Execution.playing(pkg, nodes, "Another", true))
        assertTrue(Execution.playing(pkg, nodes, "Faded", true))
    }
    @Test fun localizedSearch() {
        for (text in listOf("शोधा", "ಹುಡುಕಿ", "തിരയുക")) assertTrue(PlannerScreen.search.containsMatchIn(text))
    }
    @Test fun missingBodyCannotCompleteEmail() {
        val nodes = listOf(IndexedNode("to", "recipient_chip", "Alex"), IndexedNode("s", "subject", "Hello", editable = true))
        assertFalse(DraftFields.complete(nodes, "Alex", "Hello", "Missing message"))
    }
}
