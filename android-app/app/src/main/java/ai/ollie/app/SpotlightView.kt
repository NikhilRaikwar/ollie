package ai.ollie.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/** Transparent and non-touchable when installed as an overlay window. */
class SpotlightView(context: Context, private val screenBounds: Rect) : View(context) {
    constructor(context: Context) : this(context, Rect())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val location = IntArray(2)
    private val rings = listOf(0x2238BDF8 to 15f, 0x5538BDF8 to 8f, 0xFF38BDF8.toInt() to 3f)
    override fun onDraw(canvas: Canvas) {
        getLocationOnScreen(location)
        val d = resources.displayMetrics.density
        val pad = (3 + sin(SystemClock.uptimeMillis() / 260.0)).toFloat() * d
        val left = screenBounds.left - location[0] - pad
        val top = screenBounds.top - location[1] - pad
        val right = screenBounds.right - location[0] + pad
        val bottom = screenBounds.bottom - location[1] + pad
        for ((color, stroke) in rings) {
            paint.color = color
            paint.strokeWidth = stroke * d
            canvas.drawRoundRect(left, top, right, bottom, 12*d, 12*d, paint)
        }
        postInvalidateOnAnimation()
    }
}
