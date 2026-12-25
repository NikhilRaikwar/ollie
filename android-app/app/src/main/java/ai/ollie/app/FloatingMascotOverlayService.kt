package ai.ollie.app

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView

class FloatingMascotOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var mascot: FrameLayout? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val size = (64 * resources.displayMetrics.density).toInt()
        val bubble = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.ollie_bubble)
            contentDescription = "Open Ollie"
        }
        val image = ImageView(this).apply {
            setImageResource(R.drawable.ollie_plush)
            contentDescription = "Ollie"
            setPadding(size / 8, size / 8, size / 8, size / 8)
        }
        bubble.addView(image, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        bubble.setOnClickListener {
            val open = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(open)
        }

        val layout = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (12 * resources.displayMetrics.density).toInt()
            y = (180 * resources.displayMetrics.density).toInt()
        }
        bubble.setOnTouchListener(DragTouchListener(layout))
        mascot = bubble
        params = layout
        windowManager?.addView(bubble, layout)
    }

    override fun onDestroy() {
        mascot?.let { view -> runCatching { windowManager?.removeView(view) } }
        mascot = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private inner class DragTouchListener(private val layout: WindowManager.LayoutParams) : android.view.View.OnTouchListener {
        private var startX = 0
        private var startY = 0
        private var downX = 0f
        private var downY = 0f

        override fun onTouch(view: android.view.View, event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layout.x
                    startY = layout.y
                    downX = event.rawX
                    downY = event.rawY
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    layout.x = startX + (event.rawX - downX).toInt()
                    layout.y = startY + (event.rawY - downY).toInt()
                    windowManager?.updateViewLayout(view, layout)
                    return true
                }
            }
            return false
        }
    }
}
