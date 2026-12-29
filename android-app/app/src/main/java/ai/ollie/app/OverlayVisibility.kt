package ai.ollie.app

internal object OverlayVisibility {
    fun shouldShow(appForeground: Boolean, shieldActive: Boolean) = !appForeground && !shieldActive
    fun showStopControl(serviceRunning: Boolean, userPaused: Boolean) = serviceRunning && !userPaused
}
