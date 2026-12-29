package ai.ollie.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayVisibilityTest {
    @Test fun bubbleDoesNotCoverOllieControlsAndNeverAppearsDuringBankingPause() {
        assertFalse(OverlayVisibility.shouldShow(appForeground = true, shieldActive = false))
        assertFalse(OverlayVisibility.shouldShow(appForeground = false, shieldActive = true))
        assertTrue(OverlayVisibility.shouldShow(appForeground = false, shieldActive = false))
    }

    @Test fun stoppingATaskKeepsTheBubbleReadyButReturnsHomeToWakeState() {
        assertTrue(OverlayVisibility.showStopControl(serviceRunning = true, userPaused = false))
        assertFalse(OverlayVisibility.showStopControl(serviceRunning = true, userPaused = true))
        assertFalse(OverlayVisibility.showStopControl(serviceRunning = false, userPaused = false))
    }
}
