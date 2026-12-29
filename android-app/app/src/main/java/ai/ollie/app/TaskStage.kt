package ai.ollie.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.sin

internal enum class TaskStage(val label: String) {
    FOLLOW_UP("Listening for follow-up…"), SPEAKING("Speaking…"), LISTENING("Listening"), UNDERSTANDING("Understanding"), ACTING("Acting"),
    WAITING("Waiting"), FINISHED("Finished"), PAUSED("Paused safely"),
    NEEDS_HELP("Needs help"), INTERRUPTED("Interrupted");

    companion object {
        fun fromState(value: String): TaskStage? = when {
            value.startsWith("Speaking") -> SPEAKING
            value.startsWith("Listening for") -> FOLLOW_UP
            value.startsWith("Listening") || value.startsWith("Connecting voice") -> LISTENING
            value.startsWith("Understanding") || value.startsWith("Thinking") -> UNDERSTANDING
            value.startsWith("Acting") || value.startsWith("Opening") || value.startsWith("Tap the blue") -> ACTING
            value.startsWith("Waiting") -> WAITING
            value in setOf("All set", "Done") -> FINISHED
            value in setOf("Stopped", "Paused safely") -> INTERRUPTED
            else -> null
        }
    }
}

/** Compact, touchable overlay. The stop control remains available throughout a task. */
internal class TaskStagePill(context: Context, stop: () -> Unit) : LinearLayout(context) {
    constructor(context: Context) : this(context, {})
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private val title = TextView(context)
    private val caption = TextView(context)
    private val wave = ListeningWave(context)
    private val stopButton = TextView(context)
    var transcript: String = ""
        set(value) { field = value; caption.text = value; caption.visibility = if (value.isBlank()) View.GONE else View.VISIBLE }

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(8), dp(8), dp(8))
        background = GradientDrawable().apply { setColor(0xFFF1F9FF.toInt()); cornerRadius = dp(18).toFloat(); setStroke(dp(1), 0xFF7DD3FC.toInt()) }
        elevation = dp(6).toFloat()
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; orientation = HORIZONTAL }
        row.addView(wave, LayoutParams(dp(25), dp(20)))
        title.textSize = 13f
        title.setTextColor(0xFF164E63.toInt())
        title.setPadding(dp(5), 0, dp(6), 0)
        row.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        stopButton.apply {
            setText(R.string.stop_task); textSize = 12f; gravity = Gravity.CENTER
            minimumHeight = dp(48)
            minimumWidth = dp(48)
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply { setColor(0xFF0369A1.toInt()); cornerRadius = dp(16).toFloat() }
            setPadding(dp(10), dp(6), dp(10), dp(6))
            contentDescription = "Stop Ollie task"
            setOnClickListener { stop() }
        }
        row.addView(stopButton)
        addView(row)
        caption.textSize = 12f
        caption.setTextColor(0xFF334155.toInt())
        caption.maxLines = 3
        caption.ellipsize = TextUtils.TruncateAt.END
        caption.visibility = View.GONE
        addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        visibility = View.GONE
    }

    fun explain(reason: String) {
        title.text = reason
        title.maxLines = 3
        transcript = ""
    }

    fun show(stage: TaskStage) {
        title.maxLines = 2
        title.text = stage.label
        wave.listening = stage == TaskStage.LISTENING || stage == TaskStage.FOLLOW_UP
        wave.visibility = if (wave.listening) View.VISIBLE else View.GONE
        stopButton.visibility = if (stage in setOf(TaskStage.FINISHED, TaskStage.PAUSED, TaskStage.NEEDS_HELP, TaskStage.INTERRUPTED)) View.GONE else View.VISIBLE
        stopButton.isEnabled = stopButton.visibility == View.VISIBLE
        visibility = View.VISIBLE
    }

    private class ListeningWave(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0284C7.toInt() }
        var listening = false
        override fun onDraw(canvas: Canvas) {
            if (!listening) return
            val t = SystemClock.uptimeMillis() / 150.0
            val unit = width / 7f
            for (i in 0..4) {
                val h = height * (.28f + .56f * ((sin(t + i * .9) + 1) / 2).toFloat())
                val x = unit * (i + 1)
                canvas.drawRoundRect(x, (height-h)/2, x + unit*.55f, (height+h)/2, unit, unit, paint)
            }
            postInvalidateOnAnimation()
        }
    }
}
