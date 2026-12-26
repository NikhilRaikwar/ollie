package ai.ollie.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/** A transparent, noninteractive outline around a visible control. */
class SpotlightView(context: Context, private val screenBounds: Rect) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    override fun onDraw(canvas: Canvas) {
        val location = IntArray(2)
        getLocationOnScreen(location)
        val density = resources.displayMetrics.density
        val pulse = (2 + 2 * sin(SystemClock.uptimeMillis() / 220.0)).toFloat() * density
        val left = screenBounds.left - location[0] - pulse
        val top = screenBounds.top - location[1] - pulse
        val right = screenBounds.right - location[0] + pulse
        val bottom = screenBounds.bottom - location[1] + pulse
        paint.color = 0x6638BDF8
        paint.strokeWidth = 9 * density
        canvas.drawRoundRect(left, top, right, bottom, 12 * density, 12 * density, paint)
        paint.color = 0xFF38BDF8.toInt()
        paint.strokeWidth = 3 * density
        canvas.drawRoundRect(left, top, right, bottom, 12 * density, 12 * density, paint)
        postInvalidateOnAnimation()
    }
}
