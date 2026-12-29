package ai.ollie.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.max
import kotlin.math.min

/** A non-interactive pointer in screen coordinates. The caller executes only after arrival. */
internal class OlliePointerView(
    context: Context, private val start: PointF, private val target: Rect, private val label: String,
) : View(context) {
    constructor(context: Context) : this(context, PointF(), Rect(), "")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val art = context.getDrawable(R.drawable.ollie_plushie)
    private val d = resources.displayMetrics.density
    private var progress = 0f
    private var ripple = -1f
    private var animator: ValueAnimator? = null
    private val location = IntArray(2)

    fun glide(arrived: () -> Unit) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 480
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { progress = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!cancelled) arrived() }
            })
            start()
        }
    }

    fun tapRipple() {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 360
            addUpdateListener { ripple = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    fun dispose() { animator?.cancel(); animator = null }

    override fun onDraw(canvas: Canvas) {
        getLocationOnScreen(location)
        val saved = canvas.save()
        canvas.translate(-location[0].toFloat(), -location[1].toFloat())
        val tx = target.exactCenterX()
        val ty = target.exactCenterY()
        paint.style = Paint.Style.STROKE
        for ((color, stroke) in listOf(0x4438BDF8 to 10f, 0xFF38BDF8.toInt() to 3f)) {
            paint.color = color
            paint.strokeWidth = stroke*d
            canvas.drawRoundRect(target.left-2*d, target.top-2*d, target.right+2*d, target.bottom+2*d, 10*d, 10*d, paint)
        }
        val x = start.x + (tx-start.x)*progress
        val y = start.y + (ty-start.y)*progress - 36*d*4*progress*(1-progress)
        if (ripple >= 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (3-2*ripple)*d
            paint.color = (0xFF - (200*ripple).toInt()) shl 24 or 0x38BDF8
            canvas.drawCircle(tx, ty, (10+32*ripple)*d, paint)
        }
        paint.style = Paint.Style.FILL
        val size = 17*d
        paint.color = 0xFFBAE6FD.toInt()
        canvas.drawCircle(x, y, size + 3*d, paint)
        art?.let {
            it.setBounds((x-size).toInt(), (y-size).toInt(), (x+size).toInt(), (y+size).toInt())
            it.draw(canvas)
        }
        paint.textSize = 12*d
        val w = min(paint.measureText(label) + 20*d, max(0f, width - 12*d))
        val left = (x + 24*d).coerceIn(location[0]+6*d, max(location[0]+6*d, location[0]+width-w-6*d))
        val top = (y-15*d).coerceIn(location[1]+6*d, max(location[1]+6*d, location[1]+height-32*d))
        paint.color = 0xEE0C4A6E.toInt()
        canvas.drawRoundRect(left, top, left+w, top+28*d, 14*d, 14*d, paint)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.save()
        canvas.clipRect(left+8*d, top, left+w-6*d, top+28*d)
        canvas.drawText(label, left+10*d, top+18*d, paint)
        canvas.restore()
        canvas.restoreToCount(saved)
    }
}
