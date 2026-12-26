package ai.ollie.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.sin

/** Draws small expression details over the original plush artwork. */
class AnimatedOllieView(context: Context) : ImageView(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var expression: String = "idle"
        set(value) { field = value; invalidate() }

    init {
        setImageResource(R.drawable.ollie_plushie)
        contentDescription = "Ollie"
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (expression == "listening") {
            val pulse = .86f + .08f * sin(now / 190.0).toFloat()
            paint.color = 0x8838BDF8.toInt()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * resources.displayMetrics.density
            canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) * .5f * pulse, paint)
            paint.style = Paint.Style.FILL
        }
        super.onDraw(canvas)
        val art = drawable ?: return
        val blink = (now % 3600L) in 0L..145L
        val width = art.intrinsicWidth.toFloat()
        val height = art.intrinsicHeight.toFloat()
        if (width <= 0 || height <= 0) return
        val saved = canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        canvas.concat(imageMatrix)
        paint.color = 0xFF263744.toInt()
        val eyeHeight = when { blink -> 0.002f; expression == "listening" -> 0.016f; else -> 0.012f }
        val glance = if (expression == "thinking") sin(now / 460.0).toFloat() * .006f else 0f
        for (x in listOf(.335f, .665f)) {
            val cx = (x + glance) * width
            val cy = .437f * height
            canvas.drawOval(cx - width * .015f, cy - height * eyeHeight, cx + width * .015f, cy + height * eyeHeight, paint)
        }
        if (expression == "speaking") {
            val opening = .005f + abs(sin(now / 145.0)).toFloat() * .014f
            canvas.drawOval(width * .463f, height * (.474f - opening), width * .537f, height * (.474f + opening), paint)
            paint.color = 0x66F39BA9
            canvas.drawOval(width * .245f, height * .462f, width * .305f, height * .48f, paint)
            canvas.drawOval(width * .695f, height * .462f, width * .755f, height * .48f, paint)
        }
        canvas.restoreToCount(saved)
        postInvalidateDelayed(if (expression == "speaking" || expression == "thinking" || expression == "listening") 45L else 100L)
    }
}
