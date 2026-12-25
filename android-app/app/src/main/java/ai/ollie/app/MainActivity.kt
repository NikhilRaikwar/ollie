package ai.ollie.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(255, 249, 239)
        window.navigationBarColor = android.graphics.Color.rgb(255, 249, 239)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(36), dp(28), dp(24))
            setBackgroundColor(android.graphics.Color.rgb(255, 249, 239))
        }
        val mascot = ImageView(this).apply {
            setImageResource(R.drawable.ollie_plush)
            contentDescription = "Ollie, your little phone helper"
            layoutParams = LinearLayout.LayoutParams(dp(112), dp(112)).apply { bottomMargin = dp(16) }
        }
        val title = TextView(this).apply {
            text = "Hi, I’m Ollie"
            textSize = 28f
            setTextColor(android.graphics.Color.rgb(39, 59, 72))
        }
        val intro = TextView(this).apply {
            text = "A voice-first helper for the little things on your phone. You stay in charge of every action."
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.rgb(89, 106, 116))
            setPadding(0, dp(12), 0, dp(26))
        }
        val overlayButton = Button(this).apply {
            text = "Turn on floating Ollie"
            setOnClickListener { enableOverlay() }
        }
        val accessibilityButton = Button(this).apply {
            text = "Set up screen access"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val backendStatus = TextView(this).apply {
            text = "Backend: ${BuildConfig.BACKEND_BASE_URL}"
            textSize = 12f
            setTextColor(android.graphics.Color.rgb(110, 124, 128))
            setPadding(0, dp(24), 0, 0)
        }
        content.addView(mascot)
        content.addView(title)
        content.addView(intro, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(overlayButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(accessibilityButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(backendStatus)
        setContentView(content)
    }

    override fun onResume() {
        super.onResume()
        if (Settings.canDrawOverlays(this) && intent.getBooleanExtra(EXTRA_START_OVERLAY, false)) {
            startService(Intent(this, FloatingMascotOverlayService::class.java))
            intent.removeExtra(EXTRA_START_OVERLAY)
        }
    }

    private fun enableOverlay() {
        if (Settings.canDrawOverlays(this)) {
            startService(Intent(this, FloatingMascotOverlayService::class.java))
        } else {
            intent.putExtra(EXTRA_START_OVERLAY, true)
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_START_OVERLAY = "ai.ollie.app.START_OVERLAY"
    }
}
