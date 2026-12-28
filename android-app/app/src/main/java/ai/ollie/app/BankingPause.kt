package ai.ollie.app

/** Only Android can confirm that Ollie is no longer enabled as an accessibility service. */
internal enum class BankingPause {
    IDLE, STOPPING, OFF, CHECK_SETTINGS;

    companion object {
        fun check(enabled: Boolean?, connected: Boolean, overlayRunning: Boolean, timedOut: Boolean): BankingPause =
            when {
                enabled == false && !connected && !overlayRunning -> OFF
                timedOut -> CHECK_SETTINGS
                else -> STOPPING
            }
    }
}
