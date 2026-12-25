package ai.ollie.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.abs

class FloatingMascotOverlayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var root: LinearLayout? = null
    private var bubble: FrameLayout? = null
    private var stateLabel: TextView? = null
    private var menu: LinearLayout? = null
    private var layout: WindowManager.LayoutParams? = null
    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var audioPlayer: MediaPlayer? = null
    private var confirmationView: LinearLayout? = null
    private var pendingAction: JSONObject? = null
    private var currentGoal: String = ""
    private var currentLanguage: String = "unknown"
    private var currentLanguageStyle: String = "natural"
    private var baseUrl: String = BuildConfig.BACKEND_BASE_URL.trimEnd('/')
    private var history = JSONArray()
    private var loopStep = 0
    @Volatile private var taskCancelled = false
    private var dragged = false
    private var longPressed = false
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private val longPressAction = Runnable {
        if (!dragged) {
            longPressed = true
            menu?.visibility = if (menu?.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
    }
    private val stopAfterSixSeconds = Runnable { if (recorder != null) stopAndSendRecording() }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        if (Settings.canDrawOverlays(this)) showOverlay() else stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        currentLanguage = intent?.getStringExtra(EXTRA_LANGUAGE) ?: currentLanguage
        baseUrl = intent?.getStringExtra(EXTRA_BASE_URL)?.trimEnd('/') ?: baseUrl
        showOverlay()
        if (confirmationView == null) {
            PendingActionController.current()?.let { restored ->
                pendingAction = restored
                showConfirmation(restored)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        taskCancelled = true
        handler.removeCallbacks(stopAfterSixSeconds)
        handler.removeCallbacks(longPressAction)
        stopRecorder(delete = true)
        stopAudio()
        confirmationView?.let { runCatching { windowManager?.removeView(it) } }
        root?.let { runCatching { windowManager?.removeView(it) } }
        confirmationView = null
        root = null
        isRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun showOverlay() {
        val manager = windowManager ?: return
        val existing = root
        val existingParams = layout
        if (existing != null && existing.isAttachedToWindow && existingParams != null) {
            runCatching { manager.updateViewLayout(existing, existingParams) }
            return
        }
        if (existing != null) runCatching { manager.removeView(existing) }
        val size = dp(68)
        val rootView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }
        val button = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.ollie_bubble)
            contentDescription = "Tap Ollie to speak. Long press for screen actions."
            isClickable = true
        }
        val image = ImageView(this).apply {
            setImageResource(R.drawable.ollie_plush)
            contentDescription = "Ollie"
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        button.addView(image, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        val label = TextView(this).apply {
            text = "Ready"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(0xFF263744.toInt())
            setBackgroundColor(0xFFFDFBF7.toInt())
            visibility = View.GONE
        }
        button.addView(label, FrameLayout.LayoutParams(dp(68), dp(20), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        val rootLayout = LinearLayout.LayoutParams(size, size)
        rootView.addView(button, rootLayout)

        val menuView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(7), dp(9), dp(7))
            setBackgroundColor(0xFFFDFBF7.toInt())
            elevation = dp(8).toFloat()
            visibility = View.GONE
        }
        menu = menuView
        addMenuItem(menuView, "Read this screen") { menuView.visibility = View.GONE; readScreen() }
        addMenuItem(menuView, "Stop current task") { menuView.visibility = View.GONE; cancelCurrentTask() }
        addMenuItem(menuView, "Open Ollie Home") {
            menuView.visibility = View.GONE
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        addMenuItem(menuView, "Hide Ollie") { stopSelf() }
        rootView.addView(menuView, LinearLayout.LayoutParams(dp(170), LinearLayout.LayoutParams.WRAP_CONTENT))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(8)
            y = dp(180)
        }
        stateLabel = label
        bubble = button
        root = rootView
        layout = params
        button.setOnTouchListener { view, event -> handleTouch(view, event) }
        if (rootView.isAttachedToWindow) {
            runCatching { manager.updateViewLayout(rootView, params) }
        } else {
            runCatching { manager.addView(rootView, params) }.onFailure {
                if (it is IllegalArgumentException && rootView.isAttachedToWindow) {
                    runCatching { manager.updateViewLayout(rootView, params) }
                } else {
                    root = null
                    bubble = null
                    menu = null
                    setState("Overlay unavailable")
                }
            }
        }
    }

    private fun handleTouch(view: View, event: MotionEvent): Boolean {
        val params = layout ?: return false
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                dragged = false
                longPressed = false
                downX = event.rawX
                downY = event.rawY
                startX = params.x
                startY = params.y
                handler.postDelayed(longPressAction, 520)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val deltaX = event.rawX - downX
                val deltaY = event.rawY - downY
                if (abs(deltaX) > dp(5) || abs(deltaY) > dp(5)) {
                    dragged = true
                    handler.removeCallbacks(longPressAction)
                    params.x = startX + deltaX.toInt()
                    params.y = startY + deltaY.toInt()
                    root?.let { overlay -> runCatching { windowManager?.updateViewLayout(overlay, params) } }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressAction)
                if (!dragged && !longPressed && event.action == MotionEvent.ACTION_UP) {
                    view.performClick()
                    if (recorder == null) startRecording() else stopAndSendRecording()
                }
                return true
            }
        }
        return true
    }

    private fun addMenuItem(parent: LinearLayout, title: String, action: () -> Unit) {
        parent.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(0xFF263744.toInt())
            setPadding(dp(8), dp(10), dp(8), dp(10))
            isClickable = true
            setOnClickListener { action() }
        })
    }

    private fun startRecording() {
        taskCancelled = false
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            setState("Allow mic")
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        runCatching {
            val file = File(cacheDir, "ollie-command.m4a")
            recordingFile = file
            @Suppress("DEPRECATION")
            val nextRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            nextRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            nextRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            nextRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            nextRecorder.setAudioEncodingBitRate(96_000)
            nextRecorder.setAudioSamplingRate(16_000)
            nextRecorder.setOutputFile(file.absolutePath)
            nextRecorder.prepare()
            nextRecorder.start()
            recorder = nextRecorder
            setState("Listening…")
            handler.postDelayed(stopAfterSixSeconds, 6_000)
        }.onFailure {
            stopRecorder(delete = true)
            setState("Mic unavailable")
        }
    }

    private fun stopAndSendRecording() {
        handler.removeCallbacks(stopAfterSixSeconds)
        val file = recordingFile
        val active = recorder
        if (active == null || file == null) return
        val stopped = runCatching { active.stop() }.isSuccess
        runCatching { active.reset(); active.release() }
        recorder = null
        if (!stopped || !file.exists() || file.length() < 600) {
            file.delete()
            setState("Try a little louder")
            return
        }
        setState("Thinking…")
        currentGoal = ""
        loopStep = 0
        history = JSONArray()
        val snapshot = OllieAccessibilityService.current()?.snapshotActiveWindow() ?: JSONObject().put("nodes", JSONArray())
        val nodes = snapshot.optJSONArray("nodes") ?: JSONArray()
        val packageName = snapshot.optString("package").ifBlank { null }
        val bytes = runCatching { file.readBytes() }.getOrElse { setState("Recording unavailable"); return }
        BackendClient.voiceStep(baseUrl, bytes, currentLanguage, packageName, nodes, history) { result ->
            file.delete()
            result.onSuccess { payload ->
                if (taskCancelled) return@onSuccess
                currentGoal = payload.optString("transcript")
                currentLanguage = payload.optString("language_code").takeUnless { it.isBlank() || it == "null" } ?: currentLanguage
                currentLanguageStyle = payload.optString("language_style", "natural")
                val plan = payload.optJSONObject("plan")
                if (plan == null || currentGoal.isBlank()) {
                    setState("Couldn’t hear that")
                    return@onSuccess
                }
                val audio = runCatching { android.util.Base64.decode(payload.optString("audio_base64_wav"), android.util.Base64.DEFAULT) }.getOrNull()
                acceptPlan(plan, history, 0, audio)
            }.onFailure {
                setState("Backend unavailable")
                addActivity("Voice request could not reach the backend")
            }
        }
    }

    private fun acceptPlan(plan: JSONObject, steps: JSONArray, step: Int, audio: ByteArray?) {
        if (taskCancelled) return
        val confirmation = plan.optBoolean("requires_confirmation")
        val spoken = audio ?: ByteArray(0)
        if (confirmation) {
            pendingAction = JSONObject(plan.toString())
            PendingActionController.save(plan)
            setState("Your choice")
            showConfirmation(plan)
            if (spoken.isNotEmpty()) playWav(spoken)
            addActivity("Needs your okay: ${actionPreview(plan)}")
            return
        }
        if (spoken.isNotEmpty()) playWav(spoken)
        continuePlan(plan, steps, step)
    }

    private fun continuePlan(plan: JSONObject, steps: JSONArray, step: Int) {
        if (taskCancelled) return
        val action = plan.optString("action")
        if (action == "ask_confirmation") {
            setState("Ready")
            return
        }
        if (action == "done") {
            setState("All set")
            addActivity(doneActivity(currentGoal))
            return
        }
        val service = OllieAccessibilityService.current()
        if (service == null) {
            setState("Turn on access")
            addActivity("Enable Ollie screen access before asking it to act")
            return
        }
        val success = service.executeProposedAction(plan, userConfirmed = false)
        if (!success) {
            setState("Nothing changed")
            addActivity("Ollie could not safely find ${actionPreview(plan)}")
            return
        }
        steps.put(JSONObject().put("action", action).put("target_text", plan.optString("target_text")).put("reasoning_short", plan.optString("reasoning_short")))
        addActivity(actionActivity(plan))
        if (step >= 5) {
            setState("Paused after six steps")
            return
        }
        setState("Thinking…")
        handler.postDelayed({
            val nextSnapshot = service.snapshotActiveWindow()
            BackendClient.plan(baseUrl, currentGoal, currentLanguage, nextSnapshot.optString("package"), nextSnapshot.optJSONArray("nodes") ?: JSONArray(), steps, currentLanguageStyle) { result ->
                result.onSuccess { next ->
                    if (taskCancelled) return@onSuccess
                    val nextPlan = JSONObject().apply {
                        put("model", next.optString("model")); put("action", next.optString("action"))
                        put("target_node_id", next.opt("target_node_id")); put("target_text", next.opt("target_text"))
                        put("target_bounds", next.opt("target_bounds"))
                        put("input_text", next.opt("input_text")); put("direction", next.opt("direction")); put("package_name", next.opt("package_name"))
                        put("requires_confirmation", next.optBoolean("requires_confirmation")); put("spoken_reply", next.optString("spoken_reply")); put("reasoning_short", next.optString("reasoning_short"))
                    }
                    if (nextPlan.optBoolean("requires_confirmation")) {
                        acceptPlan(nextPlan, steps, step + 1, null)
                    } else {
                        BackendClient.synthesize(baseUrl, nextPlan.optString("spoken_reply"), currentLanguage) { speech ->
                            acceptPlan(nextPlan, steps, step + 1, speech.getOrNull())
                        }
                    }
                }.onFailure { setState("Paused safely"); addActivity("Ollie paused because the backend was unavailable") }
            }
        }, 600)
    }

    private fun showConfirmation(plan: JSONObject) {
        confirmationView?.let { runCatching { windowManager?.removeView(it) } }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(20))
            setBackgroundColor(0xFFFDFBF7.toInt())
            elevation = dp(12).toFloat()
        }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        heading.addView(ImageView(this).apply {
            setImageResource(R.drawable.ollie_plush)
            contentDescription = "Ollie"
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        heading.addView(TextView(this).apply {
            text = "Ollie wants to check one thing"
            textSize = 18f
            setTextColor(0xFF263744.toInt())
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(10), 0, 0, 0)
        })
        panel.addView(heading)
        panel.addView(TextView(this).apply {
            text = plan.optString("spoken_reply", "This action needs your approval before I continue.")
            textSize = 15f
            setTextColor(0xFF53636C.toInt())
            setPadding(0, dp(10), 0, dp(12))
        })
        panel.addView(TextView(this).apply {
            text = "Next: ${actionPreview(plan)}"
            textSize = 14f
            setTextColor(0xFF263744.toInt())
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = GradientDrawable().apply {
                setColor(0xFFEAF7FD.toInt())
                cornerRadius = dp(14).toFloat()
            }
        })
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, dp(12), 0, 0) }
        buttons.addView(Button(this).apply {
            text = "Cancel"
            setTextColor(0xFF263744.toInt())
            background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = dp(16).toFloat(); setStroke(dp(1), 0xFFE7E2D8.toInt()) }
            setOnClickListener { pendingAction = null; PendingActionController.clear(); removeConfirmation(); setState("Cancelled"); addActivity("Cancelled ${actionPreview(plan)}") }
        })
        buttons.addView(Button(this).apply {
            text = "Yes, do it"
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply { setColor(0xFF2563EB.toInt()); cornerRadius = dp(16).toFloat() }
            setOnClickListener {
                val pending = PendingActionController.current() ?: pendingAction?.let { JSONObject(it.toString()) }
                removeConfirmation()
                if (pending == null || pending.optString("action") == "ask_confirmation") {
                    setState("Tell Ollie what to do")
                    return@setOnClickListener
                }
                executeConfirmedAction(pending, attempt = 0)
            }
        })
        panel.addView(buttons)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.BOTTOM; y = dp(18) }
        confirmationView = panel
        runCatching { windowManager?.addView(panel, params) }.onFailure { confirmationView = null; setState("Confirmation unavailable") }
    }

    private fun continuePlanAfterConfirmation(snapshot: JSONObject, nextHistory: JSONArray) {
        if (taskCancelled) return
        val service = OllieAccessibilityService.current() ?: return
        handler.postDelayed({
            val current = service.snapshotActiveWindow()
            BackendClient.plan(baseUrl, currentGoal, currentLanguage, current.optString("package"), current.optJSONArray("nodes") ?: JSONArray(), nextHistory, currentLanguageStyle) { result ->
                result.onSuccess { response ->
                    if (taskCancelled) return@onSuccess
                    if (response.optBoolean("requires_confirmation")) acceptPlan(response, nextHistory, 0, null)
                    else BackendClient.synthesize(baseUrl, response.optString("spoken_reply"), currentLanguage) { speech -> acceptPlan(response, nextHistory, 0, speech.getOrNull()) }
                }.onFailure { setState("Paused safely") }
            }
        }, 900)
    }

    private fun executeConfirmedAction(pending: JSONObject, attempt: Int) {
        val service = OllieAccessibilityService.current()
        val succeeded = service?.executeProposedAction(pending, userConfirmed = true) == true
        if (succeeded) {
            pendingAction = null
            PendingActionController.clear()
            addActivity("${actionPreview(pending)} completed")
            setState("Done")
            if (currentGoal.isNotBlank()) {
                val snapshot = OllieAccessibilityService.current()?.snapshotActiveWindow()
                val nextHistory = JSONArray(history.toString()).put(JSONObject().put("action", pending.optString("action")).put("target_text", pending.optString("target_text")).put("confirmed", true))
                if (snapshot != null) continuePlanAfterConfirmation(snapshot, nextHistory)
            }
        } else if (attempt < 2) {
            handler.postDelayed({ executeConfirmedAction(pending, attempt + 1) }, 250)
        } else {
            pendingAction = null
            PendingActionController.clear()
            setState("Could not complete")
            addActivity("Could not find ${actionPreview(pending)} on the current screen")
        }
    }

    private fun removeConfirmation() {
        confirmationView?.let { runCatching { windowManager?.removeView(it) } }
        confirmationView = null
    }

    private fun cancelCurrentTask() {
        taskCancelled = true
        pendingAction = null
        stopRecorder(delete = true)
        stopAudio()
        removeConfirmation()
        setState("Stopped")
        addActivity("You stopped the current Ollie task")
    }

    private fun readScreen() {
        taskCancelled = false
        val snapshot = OllieAccessibilityService.current()?.snapshotActiveWindow()
        if (snapshot == null) {
            setState("Turn on access")
            return
        }
        setState("Reading…")
        val nodes = snapshot.optJSONArray("nodes") ?: JSONArray()
        BackendClient.plan(baseUrl, "Read this screen aloud in simple language. Do not tap or change anything.", currentLanguage, snapshot.optString("package"), nodes, JSONArray()) { result ->
            result.onSuccess { plan ->
                if (taskCancelled) return@onSuccess
                val message = plan.optString("spoken_reply", "I can’t summarize this screen yet.")
                BackendClient.synthesize(baseUrl, message, currentLanguage) { audio ->
                    if (!taskCancelled) {
                        audio.onSuccess { playWav(it); setState("Speaking…") }.onFailure { setState("Could not speak") }
                    }
                }
            }.onFailure { setState("Could not read screen") }
        }
    }

    private fun playWav(bytes: ByteArray) {
        stopAudio()
        runCatching {
            val file = File(cacheDir, "ollie-reply.wav").apply { writeBytes(bytes) }
            val player = MediaPlayer()
            audioPlayer = player
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener { it.release(); audioPlayer = null; file.delete(); if (confirmationView == null) setState("Ready") }
            player.setOnErrorListener { mediaPlayer, _, _ -> mediaPlayer.release(); audioPlayer = null; file.delete(); true }
            player.prepareAsync()
            player.setOnPreparedListener { it.start(); setState("Speaking…") }
        }.onFailure { setState("Audio unavailable") }
    }

    private fun stopAudio() {
        runCatching { audioPlayer?.stop() }
        runCatching { audioPlayer?.release() }
        audioPlayer = null
    }

    private fun stopRecorder(delete: Boolean) {
        handler.removeCallbacks(stopAfterSixSeconds)
        recorder?.let { runCatching { it.stop() }; runCatching { it.reset(); it.release() } }
        recorder = null
        if (delete) recordingFile?.delete()
        recordingFile = null
    }

    private fun setState(value: String) {
        stateLabel?.text = value
        stateLabel?.visibility = View.VISIBLE
        handler.postDelayed({ if (stateLabel?.text == value && value !in setOf("Listening…", "Thinking…", "Your choice", "Speaking…")) stateLabel?.visibility = View.GONE }, 2_500)
    }

    private fun actionPreview(plan: JSONObject): String {
        val action = plan.optString("action").replace('_', ' ')
        val target = plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
        val input = plan.optString("input_text").takeUnless { it.isBlank() || it == "null" }
        return when {
            action == "type" && input != null -> "Type: “$input”${target?.let { " into $it" } ?: ""}"
            action == "open app" -> "Open ${target ?: plan.optString("package_name").substringAfterLast('.') }"
            action == "ask confirmation" -> plan.optString("spoken_reply", "Continue with the sensitive step?")
            target != null -> "${action.replaceFirstChar { it.titlecase(Locale.getDefault()) }} “$target”"
            else -> action.replaceFirstChar { it.titlecase(Locale.getDefault()) }
        }
    }

    private fun actionActivity(plan: JSONObject): String {
        val action = plan.optString("action")
        val target = plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
        return when (action) {
            "open_app" -> "Opened ${target ?: appName(plan.optString("package_name"))}"
            "tap" -> if (target.isNullOrBlank()) "Tapped a screen control" else "Tapped $target"
            "type" -> if (target.isNullOrBlank()) "Entered text" else "Entered text in $target"
            "scroll" -> "Scrolled ${plan.optString("direction", "down") }"
            "done" -> doneActivity(currentGoal)
            else -> actionPreview(plan)
        }
    }

    private fun doneActivity(goal: String): String {
        val apps = listOf("YouTube", "WhatsApp", "Instagram", "Settings", "Chrome", "Calculator", "Camera", "Phone")
        val app = apps.firstOrNull { goal.contains(it, ignoreCase = true) }
        return when {
            goal.contains("screen", true) -> "Explained this screen"
            app != null && goal.contains("photo", true) -> "Explained $app photo steps"
            app != null -> "Explained $app steps"
            else -> "Answered your question"
        }
    }

    private fun appName(packageName: String): String {
        val known = mapOf(
            "com.google.android.youtube" to "YouTube",
            "com.whatsapp" to "WhatsApp",
            "com.instagram.android" to "Instagram",
            "com.android.chrome" to "Chrome",
            "com.android.settings" to "Settings",
        )
        return known[packageName] ?: runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault("the app")
    }

    private fun addActivity(line: String) {
        if (line.isBlank() || line.contains("ask confirmation", true)) return
        val prefs = getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE)
        val current = prefs.getString("activity_log", "").orEmpty().lines().filter(String::isNotBlank).toMutableList()
        current.add(0, line.take(100))
        prefs.edit().putString("activity_log", current.take(5).joinToString("\n")).apply()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Ollie voice helper", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ollie_bubble)
            .setContentTitle("Ollie is ready")
            .setContentText("Tap the floating Ollie to ask for help")
            .setOngoing(true)
            .setContentIntent(openApp)
            .build()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val ACTION_START = "ai.ollie.app.START_OVERLAY"
        const val ACTION_STOP = "ai.ollie.app.STOP_OVERLAY"
        const val EXTRA_LANGUAGE = "ai.ollie.app.LANGUAGE"
        const val EXTRA_BASE_URL = "ai.ollie.app.BASE_URL"
        private const val CHANNEL_ID = "ollie_voice_helper"
        private const val NOTIFICATION_ID = 58
        @Volatile var isRunning: Boolean = false
            private set
    }
}
