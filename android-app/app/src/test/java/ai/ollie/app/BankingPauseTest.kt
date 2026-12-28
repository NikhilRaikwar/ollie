package ai.ollie.app

import org.junit.Assert.assertEquals
import org.junit.Test

class BankingPauseTest {
    @Test fun hidingTheBubbleAloneIsNotEnough() {
        assertEquals(BankingPause.STOPPING, BankingPause.check(true, true, false, false))
        assertEquals(BankingPause.CHECK_SETTINGS, BankingPause.check(true, false, false, true))
    }

    @Test fun waitForBothServicesToStop() {
        assertEquals(BankingPause.STOPPING, BankingPause.check(false, true, false, false))
        assertEquals(BankingPause.STOPPING, BankingPause.check(false, false, true, false))
        assertEquals(BankingPause.OFF, BankingPause.check(false, false, false, false))
    }

    @Test fun noFalseSuccessWhenAndroidCannotConfirm() {
        assertEquals(BankingPause.STOPPING, BankingPause.check(null, false, false, false))
        assertEquals(BankingPause.CHECK_SETTINGS, BankingPause.check(null, false, false, true))
        assertEquals(BankingPause.CHECK_SETTINGS, BankingPause.check(false, true, false, true))
    }

    @Test fun manualDisableInSettingsIsVerifiedOnReturn() {
        assertEquals(BankingPause.OFF, BankingPause.check(false, false, false, true))
    }
}
