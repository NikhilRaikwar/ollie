package ai.ollie.app

import org.junit.Assert.*
import org.junit.Test

class TurnTimingTest {
    @Test fun onlyOptInCombinesWakeAndFollowUp() {
        assertFalse(WakeGate.followWithoutName(true, true))
        assertTrue(WakeGate.followWithoutName(true, false, true))
        assertTrue(WakeGate.followWithoutName(false, false, true))
    }
    @Test fun pauseIncludesSilenceAlreadyObserved() {
        assertEquals(750L, TurnTiming.waitFor("Open YouTube", 700))
        assertEquals(80L, TurnTiming.waitFor("Play Faded on YouTube", 700))
        assertEquals(0L, TurnTiming.waitFor("stop", 0))
        assertEquals(1450L, TurnTiming.waitFor("Shivam ko", 0))
    }
}
