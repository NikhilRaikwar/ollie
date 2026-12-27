package ai.ollie.app

import kotlinx.coroutines.flow.first
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Rect
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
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
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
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
    private var stagePill: TaskStagePill? = null
    private var dismissTarget: TextView? = null
    private var dismissTargetParams: WindowManager.LayoutParams? = null
    private var dismissHover = false
    private var layout: WindowManager.LayoutParams? = null
    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var audioPlayer: MediaPlayer? = null
    private var streamPlayback: VoicePlayback? = null
    private var speakingAnimator: ObjectAnimator? = null
    private var floatAnimator: ObjectAnimator? = null
    private var confirmationView: LinearLayout? = null
    private var pendingAction: JSONObject? = null
    private var retryActionKey: String? = null
    private var goalState: GoalState? = null
    private var currentGoal: String = ""
    private var currentLanguage: String = "unknown"
    private var currentLanguageStyle: String = "natural"
    private var baseUrl: String = BuildConfig.OLLIE_BACKEND_BASE_URL.trimEnd('/')
    private var history = JSONArray()
    private var loopStep = 0
    @Volatile private var taskCancelled = false
    @Volatile private var taskBusy = false
    @Volatile private var speaking = false
    private var micLockedUntil = 0L
    private val coordinator = TaskCoordinator()
    private val taskGeneration: Long get() = coordinator.generation
    private var voiceCapture: VoiceCapture? = null
    private var voiceTurnActive = false
    private var lastSpoken = ""
    private var taskShowMe = false
    private var spotlight: View? = null
    private var pointer: OlliePointerView? = null
    private var finishedReply = false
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

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        BackendClient.health(baseUrl) { /* silent Render warmup */ }
        if (Settings.canDrawOverlays(this)) showOverlay() else stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        currentLanguage = intent?.getStringExtra(EXTRA_LANGUAGE) ?: currentLanguage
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
        follow.clear()
        guidedNext = null
        coordinator.interrupt()
        voiceCapture?.stop(); voiceCapture = null
        hideSpotlight()
        hidePointer()
        taskCancelled = true
        handler.removeCallbacks(longPressAction)
        stopRecorder(delete = true)
        stopAudio()
        floatAnimator?.cancel()
        dismissTarget?.let { runCatching { windowManager?.removeView(it) } }
        confirmationView?.let { runCatching { windowManager?.removeView(it) } }
        root?.let { runCatching { windowManager?.removeView(it) } }
        confirmationView = null
        dismissTarget = null
        root = null
        isRunning = false
        coordinator.close()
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
        val bubbleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val button = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.ollie_bubble)
            contentDescription = "Tap Ollie to speak. Long press for screen actions."
            isClickable = true
        }
        val image = AnimatedOllieView(this).apply {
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
        floatAnimator = ObjectAnimator.ofFloat(image, View.TRANSLATION_Y, -dp(2).toFloat(), dp(2).toFloat()).apply {
            duration = 1750
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
        val rootLayout = LinearLayout.LayoutParams(size, size)
        bubbleRow.addView(button, rootLayout)
        rootView.gravity = Gravity.START
        rootView.addView(bubbleRow)
        stagePill = TaskStagePill(this) { cancelCurrentTask() }
        rootView.addView(stagePill, LinearLayout.LayoutParams(dp(230), LinearLayout.LayoutParams.WRAP_CONTENT))

        val menuView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(7), dp(9), dp(7))
            setBackgroundColor(0xFFFDFBF7.toInt())
            elevation = dp(8).toFloat()
            visibility = View.GONE
        }
        menu = menuView
        addMenuItem(menuView, "Read this screen") { menuView.visibility = View.GONE; readScreen() }
        addMenuItem(menuView, "Toggle Show Me mode") {
            val prefs = getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE)
            val enabled = !prefs.getBoolean("show_me", false)
            prefs.edit().putBoolean("show_me", enabled).apply()
            menuView.visibility = View.GONE
            setState(if (enabled) "Show Me on" else "Do It For Me on")
        }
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
                    updateDismissTarget(event.rawX, event.rawY)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressAction)
                val dismiss = event.action == MotionEvent.ACTION_UP && isOverDismissTarget(event.rawX, event.rawY)
                hideDismissTarget()
                if (dismiss) {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    stopSelf()
                    return true
                }
                if (!dragged && !longPressed && event.action == MotionEvent.ACTION_UP) {
                    view.performClick()
                    onBubbleTap()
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

    private val follow = FollowUp()
    private val conversation = Conversation()
    private var guidedNext: (() -> Unit)? = null
    private fun now() = android.os.SystemClock.elapsedRealtime()

    private fun safeMic(auto: Boolean): Boolean = runCatching {
        val mode = getSystemService(android.media.AudioManager::class.java).mode
        val known = checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == 0
        getSystemService(android.os.PowerManager::class.java).isInteractive &&
            !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked &&
            mode == android.media.AudioManager.MODE_NORMAL &&
            (if (known) !getSystemService(android.telecom.TelecomManager::class.java).isInCall else !auto)
    }.getOrDefault(false)

    private fun afterSpeech(generation: Long) {
        if (taskCancelled || generation != taskGeneration || confirmationView != null || goalState?.intent == "place_call" ||
            (taskBusy && guidedNext == null)) return
        val app = OllieAccessibilityService.current()?.snapshotActiveWindow()?.optString("package").orEmpty()
        conversation.remember(currentGoal, lastSpoken, app)
        setState("Ready")
        if (!getSharedPreferences("ollie_preferences", MODE_PRIVATE).getBoolean("follow", false)) return
        follow.finished(now())
        handler.postDelayed({
            if (generation == taskGeneration && !taskCancelled && !speaking && streamPlayback == null &&
                voiceCapture == null && follow.listening(now(), safeMic(true))) startRecording(true)
        }, 400)
    }

    private fun onBubbleTap() {
        if (voiceTurnActive) { voiceCapture?.finish(); return }
        if (taskBusy || speaking || streamPlayback != null || pendingAction != null) cancelCurrentTask()
        startRecording()
    }

    private fun startRecording(auto: Boolean = false) {
        if (!safeMic(auto)) { setState("Voice paused"); return }
        if (!auto && micLockedUntil > now()) {
            val id = taskGeneration
            handler.postDelayed({ if (id == taskGeneration && voiceCapture == null) startRecording() }, 400)
            return
        }
        if (!auto) {
            voiceCapture?.stop()
            voiceCapture = null
            coordinator.interrupt()
            taskCancelled = false
            finishedReply = false
            hideSpotlight()
            hidePointer()
            stopAudio()
            removeConfirmation()
            pendingAction = null
            setTaskBusy(false)
            taskShowMe = getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE).getBoolean("show_me", false)
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            setState("Allow mic")
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val id = taskGeneration
        var session: VoiceCapture? = null
        val listener = object : VoiceCapture.Listener {
            private fun current() = voiceCapture === session
            override fun speechStarted() {
                if (!current()) return
                voiceTurnActive = true
                if (guidedNext == null && (taskBusy || speaking || streamPlayback != null)) {
                    coordinator.interrupt()
                    taskCancelled = true
                    stopAudio()
                    hideSpotlight()
                    hidePointer()
                    setTaskBusy(false)
                }
                setState("Listening…")
            }
            override fun streamStatus(ready: Boolean) {
                if (current() && voiceTurnActive && !taskBusy && !speaking) {
                    setState(if (auto) "Listening for follow-up…" else "Listening…")
                    if (!ready) stagePill?.transcript = "Live captions unavailable. Using recorded voice."
                }
            }
            override fun partial(text: String) {
                if (current() && text.isNotBlank()) {
                    if (taskBusy || speaking || streamPlayback != null) speechStarted()
                    voiceTurnActive = true
                    setState("Listening…")
                    stagePill?.transcript = text
                }
            }
            override fun final(text: String, language: String) {
                if (!current()) return
                session?.stop()
                voiceCapture = null
                voiceTurnActive = false
                if (text.isBlank()) { setTaskBusy(false); setState("Ready"); return }
                beginTranscript(text, language)
            }
            override fun fallback(wav: ByteArray) {
                if (!current()) return
                session?.stop()
                voiceCapture = null
                voiceTurnActive = false
                setTaskBusy(true)
                setState("Understanding…")
                val generation = taskGeneration
                BackendClient.transcribe(baseUrl, wav) { result ->
                    if (generation != taskGeneration) return@transcribe
                    result.onSuccess { beginTranscript(it.optString("transcript"), it.optString("language_code", "unknown")) }
                        .onFailure { setTaskBusy(false); setState("Could not hear the request") }
                }
            }
            override fun unavailable() {
                if (!current()) return
                session?.stop()
                voiceCapture = null
                voiceTurnActive = false
                setTaskBusy(false)
                if (auto) { cancelCurrentTask(); setState("Ready") } else setState("No speech detected")
            }
        }
        val capture = VoiceCapture(baseUrl, id, listener, auto) { safeMic(auto) }
        session = capture
        voiceCapture = capture
        voiceTurnActive = true
        if (!capture.start()) {
            voiceCapture = null
            voiceTurnActive = false
            setState("Mic unavailable")
            return
        }
        val vibrator = getSystemService(android.os.Vibrator::class.java)
        runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE)) }
        stagePill?.transcript = ""
        setState(if (auto) "Listening for follow-up…" else "Connecting voice…")
    }

    private fun beginTranscript(text: String, detectedLanguage: String) {
        if (follow.stop(text)) { cancelCurrentTask(); setState("Ready"); return }
        val advance = guidedNext
        if (advance != null && text.trim().trimEnd('.', '!').lowercase() in setOf("done","next","next step","ho gaya","हो गया","अगला")) {
            advance()
            return
        }
        if (advance != null) cancelCurrentTask()
        lastSpoken = ""
        val goal = text.trim()
        if (UniversalCommands.isNoise(goal)) { setTaskBusy(false); setState("Ready"); return }
        val style = LocalIntentRouter.languageStyle(goal, if (detectedLanguage == "or-IN") "od-IN" else detectedLanguage)
        currentLanguage = style.first
        currentLanguageStyle = style.second
        if (Regex("(?i)^(hindi (me|mein) bolo|हिंदी में बोलो)[.!?]?$").matches(goal)) {
            currentLanguage = "hi-IN"
            currentLanguageStyle = "warm_hindi"
        }
        if (Guard.blocked(goal)) {
            cancelCurrentTask()
            setState("Please handle this step yourself")
            return
        }
        val pending = goalState
        if (pending?.awaitingAnswerFor != null && !Guard.confirm(goal) && !goal.contains("brightness", true) && (!UniversalCommands.isNewCommand(goal) || EmailAddress.candidates(goal).isNotEmpty())) {
            if (!pending.answer(goal)) {
                setTaskBusy(false); setState("Please confirm the email address"); return
            }
            val generation = coordinator.interrupt()
            taskCancelled = false
            stagePill?.transcript = ""
            setTaskBusy(true)
            runEmailDraft(pending, generation)
            return
        }
        goalState = null
        retryActionKey = null
        val generation = coordinator.interrupt()
        taskCancelled = false
        currentGoal = goal
        taskShowMe = getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE).getBoolean("show_me", false) ||
            UniversalCommands.isShowMe(goal)
        history = JSONArray()
        loopStep = 0
        finishedReply = false
        stagePill?.transcript = ""
        val lowerBrightness = Regex("(?i)brightness|ब्राइटनेस").containsMatchIn(goal) &&
            Regex("(?i)lower|reduce|dim|decrease|kam|कम").containsMatchIn(goal)
        val settingsPage = if (lowerBrightness) SettingsPage.DISPLAY else PlatformSettings.page(goal)
        if (settingsPage != null && !taskShowMe && UniversalCommands.wifiDesired(goal) == null &&
            UniversalCommands.bluetoothDesired(goal) == null) {
            val access = OllieAccessibilityService.current()
            if (access == null) { setTaskBusy(false); setState("Turn on access"); return }
            coordinator.runCurrent(generation) {
                val opened = PlatformSettings.open(this@FloatingMascotOverlayService, access, settingsPage) {
                    coordinator.isCurrent(generation) && !taskCancelled
                }
                if (!coordinator.isCurrent(generation)) return@runCurrent
                val ok = opened && (!lowerBrightness || access.lowerBrightness())
                if (taskCancelled || generation != taskGeneration) return@runCurrent
                setTaskBusy(false)
                setState(if (ok) "All set" else "Please check Settings")
                if (ok) speakText(GoalPhrases.completion(goal, currentLanguage, currentLanguageStyle), generation)
            }
            return
        }
        val local = LocalIntentRouter.route(goal)
        if (local?.optString("action") == "stop") { cancelCurrentTask(); return }
        setTaskBusy(true)
        setState("Understanding…")
        if (local != null && !taskShowMe) {
            when (local.optString("action")) {
                "back", "home" -> continuePlan(local, history, 0)
                else -> continuePlan(local, history, 0)
            }
            speakText(local.optString("spoken_reply"), generation)
            return
        }
        val wifiDesired = UniversalCommands.wifiDesired(goal)
        if (wifiDesired != null && !taskShowMe) {
            val access = OllieAccessibilityService.current()
            if (access == null) { setTaskBusy(false); setState("Turn on access"); return }
            coordinator.runCurrent(generation) {
                val ok = UniversalWifiTask(this@FloatingMascotOverlayService, access,
                    { coordinator.isCurrent(generation) && !taskCancelled },
                    beforeAction = { bounds, label ->
                        val arrived = glideTo(bounds, label, generation)
                        if (arrived) rippleAndDismiss()
                        arrived
                    },
                    stage = { if (coordinator.isCurrent(generation)) setState(it) }).run(wifiDesired)
                if (!coordinator.isCurrent(generation)) return@runCurrent
                setTaskBusy(false)
                setState(if (ok) "All set" else "Please check Wi-Fi settings")
                if (ok) addActivity("Wi-Fi state verified") else addActivity("Ollie paused", "Please use the Wi-Fi switch on screen.")
                if (ok) speakText(GoalPhrases.completion(goal, currentLanguage, currentLanguageStyle), generation)
            }
            return
        }
        val bluetoothDesired = UniversalCommands.bluetoothDesired(goal)
        if (bluetoothDesired != null && !taskShowMe) {
            val access = OllieAccessibilityService.current()
            if (access == null) { setTaskBusy(false); setState("Turn on access"); return }
            coordinator.runCurrent(generation) {
                val ok = UniversalBluetoothTask(this@FloatingMascotOverlayService, access,
                    { coordinator.isCurrent(generation) && !taskCancelled },
                    beforeAction = { bounds, label ->
                        val arrived = glideTo(bounds, label, generation)
                        if (arrived) rippleAndDismiss()
                        arrived
                    },
                    stage = { if (coordinator.isCurrent(generation)) setState(it) }).run(bluetoothDesired)
                if (!coordinator.isCurrent(generation)) return@runCurrent
                setTaskBusy(false)
                setState(if (ok) "All set" else "Please check Bluetooth settings")
                if (ok) addActivity("Bluetooth state verified") else addActivity("Ollie paused", "Please use the Bluetooth switch on screen.")
                if (ok) speakText(GoalPhrases.completion(goal, currentLanguage, currentLanguageStyle), generation)
            }
            return
        }
        val appResolution = AppResolution(this)
        val callChannel = CallIntentRouter.channel(goal)
        val explicit = if (callChannel != null) appResolution.callTarget(callChannel) else {
            val mentions = appResolution.mentioned(goal)
            if (mentions.size > 1) {
                setTaskBusy(false); setState("Please name one app"); return
            }
            mentions.singleOrNull()
        }
        if (callChannel != null && explicit == null) {
            setTaskBusy(false)
            val appName = when (callChannel) {
                CallChannel.PHONE -> "Phone"
                CallChannel.WHATSAPP -> "WhatsApp"
                CallChannel.TELEGRAM -> "Telegram"
                CallChannel.INSTAGRAM -> "Instagram"
            }
            setState("$appName is not installed")
            addActivity("Call app unavailable", "Install $appName or ask for a different calling app")
            return
        }
        goalState = GoalState(goal, intent = if (callChannel != null) "place_call" else "other",
            targetApp = explicit?.label, targetPackage = explicit?.packageName)
        if (!taskShowMe && UniversalCommands.isEmailDraft(goal, explicit?.let { it.packageName in AppResolution(this).emailHandlers() } == true)) {
            BackendClient.goal(baseUrl, goal, currentLanguage, currentLanguageStyle, generation, conversation.json(), explicit?.label, "draft_email") { result ->
                if (generation != taskGeneration || taskCancelled) return@goal
                val plan = result.getOrNull()
                if (plan == null || plan.optString("intent") != "draft_email") { setTaskBusy(false); setState("Could not prepare the draft"); return@goal }
                val parsed = GoalState.fromPlan(goal, plan)
                val addresses = EmailAddress.candidates(goal)
                if (addresses.size > 1) {
                    setTaskBusy(false); setState("Please provide one email address"); return@goal
                }
                val slots = parsed.slots.toMutableMap()
                if (addresses.size == 1) slots["to"] = EmailAddress.normalize(addresses.single()) ?: addresses.single()
                val state = GoalState(goal, intent = "draft_email", targetApp = explicit?.label, slots = slots,
                    subgoals = parsed.subgoals, targetPackage = explicit?.packageName)
                goalState = state
                runEmailDraft(state, generation)
            }
        } else requestInitialPlan(goal, generation)

    }

    private fun runEmailDraft(state: GoalState, generation: Long) {
        val access = OllieAccessibilityService.current()
        if (access == null) { setTaskBusy(false); setState("Turn on access"); return }
        coordinator.runCurrent(generation) {
            val result = UniversalEmailDraft(this@FloatingMascotOverlayService, access, state,
                { coordinator.isCurrent(generation) && !taskCancelled },
                beforeAction = { bounds, label ->
                    val arrived = glideTo(bounds, label, generation)
                    if (arrived) rippleAndDismiss()
                    arrived
                },
                stage = { if (coordinator.isCurrent(generation)) setState(it) }).run()
            if (!coordinator.isCurrent(generation)) return@runCurrent
            when (result) {
                DraftResult.Complete -> {
                    finishedReply = true
                    setTaskBusy(false); setState("All set")
                    addActivity("Draft ready", "Review your draft in the email app")
                    speakText(GoalPhrases.text("complete", currentLanguage, currentLanguageStyle), generation)
                }
                is DraftResult.NeedInput -> {
                    setTaskBusy(false); setState("Listening…")
                    stagePill?.transcript = result.prompt
                    stagePill?.show(TaskStage.LISTENING)
                    speakText(result.prompt, generation)
                }
                is DraftResult.Blocked -> {
                    setTaskBusy(false); setState("Needs your help")
                    addActivity("Ollie paused", result.message)
                }
            }
        }
    }

    private fun requestInitialPlan(goal: String, generation: Long) {
        val snapshot = OllieAccessibilityService.current()?.snapshotActiveWindow() ?: JSONObject().put("nodes", JSONArray())
        val pinned = goalState?.targetPackage
        if (!taskShowMe && pinned != null && snapshot.optString("package") != pinned) {
            val launch = JSONObject().put("action", "open_app").put("package_name", pinned)
                .put("is_terminal", false).put("requires_confirmation", false)
            continuePlan(launch, history, 0); return
        }
        BackendClient.plan(baseUrl, goal, currentLanguage, snapshot.optString("package"),
            snapshot.optJSONArray("nodes") ?: JSONArray(), history, currentLanguageStyle,
            (goalState?.toJson() ?: JSONObject()).put("turns", conversation.json()), generation) { result ->
            if (generation != taskGeneration || taskCancelled) return@plan
            result.onSuccess { plan ->
                val accepted = keepCallGoalInItsApp(plan)
                acceptPlan(accepted, history, 0, null)
                if (!taskCancelled && !taskShowMe && accepted.optString("action") !in setOf("done", "ask_confirmation") &&
                    !accepted.optBoolean("requires_confirmation")) speakText(accepted.optString("spoken_reply"), generation)
            }.onFailure { setTaskBusy(false); setState("Could not understand the request") }
        }
    }

    private fun acceptPlan(plan: JSONObject, steps: JSONArray, step: Int, audio: ByteArray?) {
        if (taskCancelled) return
        val acceptedPlan = keepCallGoalInItsApp(plan)
        val label = acceptedPlan.optString("target_text")
        val tap = acceptedPlan.optString("action") == "tap"
        if (Guard.blocked(currentGoal) || (tap && Guard.blocked(label))) {
            setTaskBusy(false)
            setState("Please handle this step yourself")
            return
        }
        val confirmation = acceptedPlan.optBoolean("requires_confirmation") ||
            (tap && (Guard.confirm(label) || (goalState?.intent == "place_call" &&
                !label.contains("search", true) && !label.contains("खोज"))))
        if (confirmation) acceptedPlan.put("requires_confirmation", true)
        val spoken = audio ?: ByteArray(0)
        if (confirmation) {
            pendingAction = JSONObject(acceptedPlan.toString())
            PendingActionController.save(acceptedPlan)
            setState("Your choice")
            setTaskBusy(true)
            showConfirmation(acceptedPlan)
            if (spoken.isNotEmpty()) playReplyOnce(acceptedPlan.optString("spoken_reply"), spoken)
            else speakText(acceptedPlan.optString("spoken_reply").takeUnless { it.isBlank() || it == "null" }
                ?: "Please review this action before continuing.", taskGeneration)
            addActivity("Needs your okay", "Review the next step before Ollie continues")
            return
        }
        // Intermediate actions are visual. Speak only at task boundaries.
        continuePlan(acceptedPlan, steps, step)
    }

    private fun keepCallGoalInItsApp(plan: JSONObject): JSONObject {
        val state = goalState ?: return plan
        val channel = CallIntentRouter.channel(currentGoal)
        if (state.intent != "place_call" && channel == null) return plan
        val target = state.targetPackage ?: channel?.let { AppResolution(this).callTarget(it)?.packageName } ?: return plan
        val action = plan.optString("action")
        val namedPackage = plan.optString("package_name").takeUnless { it.isBlank() || it == "null" }
        val leavesCallFlow = action in setOf("open_url", "search_youtube", "web_search", "done") ||
            (action == "open_app" && namedPackage != target)
        if (!leavesCallFlow) return plan

        val currentPackage = OllieAccessibilityService.current()?.snapshotActiveWindow()?.optString("package").orEmpty()
        val app = state.targetApp?.takeIf { it.isNotBlank() } ?: "Phone"
        plan.put("target_node_id", JSONObject.NULL)
            .put("target_bounds", JSONObject.NULL)
            .put("input_text", JSONObject.NULL)
            .put("direction", JSONObject.NULL)
            .put("url", JSONObject.NULL)
            .put("query", JSONObject.NULL)
            .put("requires_confirmation", false)
        if (currentPackage == target) {
            plan.put("action", "ask_confirmation")
                .put("is_terminal", false)
                .put("package_name", target)
                .put("spoken_reply", if (currentLanguage == "hi-IN" && currentLanguageStyle == "casual_hinglish")
                    "Main $app mein hi hoon. Contact ka exact naam bolo ya screen par select karo."
                else "I stayed in $app. Please say the contact’s exact name or select it on screen.")
                .put("reasoning_short", "Blocked an unrelated app action while continuing the call request.")
        } else {
            plan.put("action", "open_app")
                .put("is_terminal", false)
                .put("package_name", target)
                .put("target_text", app)
                .put("spoken_reply", "Opening $app.")
                .put("reasoning_short", "Kept the call request in its selected calling app.")
        }
        if (action == "open_app" && namedPackage == target) plan.put("target_text", app)
        return plan
    }

    private fun continuePlan(plan: JSONObject, steps: JSONArray, step: Int, visualized: Boolean = false) {
        if (taskCancelled) return
        val action = plan.optString("action")
        if (taskShowMe && action in setOf("open_app", "open_url", "web_search", "search_youtube", "back")) {
            setTaskBusy(false)
            setState("Open the requested screen to continue")
            return
        }
        if (action == "ask_confirmation") {
            setTaskBusy(false)
            setState("Ready")
            val reply = plan.optString("spoken_reply").takeIf { it.isNotBlank() && it != "null" }
            if (reply != null) speakText(reply, taskGeneration)
            return
        }
        if (action == "done") {
            setTaskBusy(false)
            setState("All set")
            addActivity(doneActivity(currentGoal))
            finishedReply = true
            val reply = plan.optString("spoken_reply").takeIf { it.isNotBlank() && it != "null" }
                ?: GoalPhrases.completion(currentGoal, currentLanguage, currentLanguageStyle)
            speakText(reply, taskGeneration)
            return
        }
        if (!visualized && action in setOf("tap", "type", "scroll")) {
            val access = OllieAccessibilityService.current()
            val bounds = access?.boundsForProposedAction(plan)
            if (bounds != null) {
                val generation = taskGeneration
                coordinator.runCurrent(generation) {
                    val arrived = glideTo(bounds, actionLabel(plan), generation)
                    if (!arrived || !coordinator.isCurrent(generation)) return@runCurrent
                    val fresh = access?.boundsForProposedAction(plan)
                    if (fresh == null || !Rect.intersects(bounds, fresh) ||
                        kotlin.math.abs(fresh.centerX() - bounds.centerX()) > dp(16) ||
                        kotlin.math.abs(fresh.centerY() - bounds.centerY()) > dp(16)) {
                        hidePointer()
                        setTaskBusy(false); setState("Control moved. Please try again.")
                        return@runCurrent
                    }
                    if (taskShowMe) hidePointer() else rippleAndDismiss()
                    continuePlan(plan, steps, step, visualized = true)
                }
                return
            }
        }
        if (goalState?.takeStep() == false) { setTaskBusy(false); setState("Task limit reached"); return }
        val tuple = actionKey(plan)
        val retryAllowed = retryActionKey == tuple
        if (retryAllowed) retryActionKey = null
        if (!retryAllowed && steps.length() > 0 && steps.optJSONObject(steps.length() - 1)?.optString("key") == tuple) {
            setTaskBusy(false)
            setState("Please choose the next step yourself")
            addActivity("Ollie paused", "The same step was proposed twice")
            return
        }
        val service = OllieAccessibilityService.current()
        val before = service?.snapshotActiveWindow()
        if (taskShowMe && action in setOf("tap", "type", "scroll")) {
            val bounds = service?.boundsForProposedAction(plan)
            if (bounds == null || bounds.isEmpty) {
                setTaskBusy(false); setState("Control not visible"); return
            }
            val generation = taskGeneration
            val clickVersion = service.lastClick?.sequence ?: 0L
            val id = plan.optString("target_node_id")
            showSpotlight(bounds)
            setTaskBusy(true)
            setState("Tap the blue ring")
            val guidance = GoalPhrases.guidance(action, plan.optString("target_text"), currentLanguage, currentLanguageStyle)
            stagePill?.transcript = guidance
            guidedNext = {
                val fresh = service.snapshotActiveWindow()
                if (fresh.optString("package").isNotBlank() && windowKey(fresh) != windowKey(before)) {
                    guidedNext = null
                    coordinator.observe(generation) { completeVerifiedAction(plan, steps, step, tuple, before) }
                } else {
                    lastSpoken = ""
                    speakText(guidance, generation)
                }
            }
            speakText(guidance, generation)
            coordinator.observe(generation) {
                val interacted = service.awaitScreen(60000) {
                    if (!coordinator.isCurrent(generation) || taskCancelled) return@awaitScreen false
                    when (action) {
                        "type" -> service.liveTarget(id, afterAction = true)?.let {
                            NodeMatching.verifiedType(plan.optString("input_text"), it.text?.toString().orEmpty())
                        } == true
                        "scroll" -> windowKey(service.snapshotActiveWindow()) != windowKey(before)
                        else -> service.lastClick?.let {
                            it.sequence > clickVersion && it.packageName == before?.optString("package") &&
                                (it.bounds.contains(bounds.centerX(), bounds.centerY()) || bounds.contains(it.bounds.centerX(), it.bounds.centerY()))
                        } == true
                    }
                }
                if (!coordinator.isCurrent(generation) || taskCancelled) return@observe
                hideSpotlight()
                guidedNext = null
                val verified = interacted && (action != "tap" || service.verifyAction(plan, before, null, clickVersion, bounds))
                if (!verified) {
                    setTaskBusy(false); setState("Paused safely")
                    addActivity("Ollie paused", "The highlighted step was not verified")
                    return@observe
                }
                completeVerifiedAction(plan, steps, step, tuple, before)
            }
            return
        }
        goalState?.rememberScreen(windowKey(before))
        if (action == "open_app") {
            goalState?.targetPackage?.let { plan.put("package_name", it) }
        }
        val pinned = goalState?.targetPackage
        if (pinned != null && action in setOf("tap", "type", "scroll") &&
            before?.optString("package") != pinned) {
            setTaskBusy(false); setState("The requested app is not open"); return
        }
        val expectedPackage = if (action == "open_app") AppResolution(this).resolve(
            plan.optString("package_name").takeUnless { it.isBlank() || it == "null" } ?: plan.optString("target_text")
        ) else null
        val clickVersion = if (action == "tap") service?.lastClick?.sequence ?: 0L else null
        val expectedBounds = if (action == "tap") service?.boundsForProposedAction(plan) else null
        val bound = action !in setOf("tap", "type", "scroll") ||
            service?.bindTarget(plan, action == "type") != null
        if (bound && action !in setOf("tap", "type", "scroll")) {
            setState("Acting…")
            if (action == "open_app") stagePill?.transcript = "Opening " +
                plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
                    .orEmpty().ifBlank { "app" }
        }
        val success = bound && (executeNativeAction(plan) || service?.executeProposedAction(plan, userConfirmed = false) == true)
        if (!success && service == null && action !in setOf("open_url", "search_youtube", "web_search", "open_app")) {
            setTaskBusy(false)
            setState("Turn on access")
            addActivity("Screen access is needed", "Enable Ollie Accessibility in Settings to continue")
            return
        }
        if (!success) {
            val state = goalState
            if (service != null && state != null && state.recoveryCount < 2 && state.canStep()) {
                state.recoveryCount++
                steps.put(JSONObject().put("action", action).put("target_text", plan.optString("target_text"))
                    .put("status", "control_not_found"))
                val generation = taskGeneration
                setState("Waiting…")
                handler.postDelayed({
                    if (generation != taskGeneration || taskCancelled) return@postDelayed
                    val snapshot = service.snapshotActiveWindow()
                    BackendClient.plan(baseUrl, currentGoal, currentLanguage, snapshot.optString("package"),
                        snapshot.optJSONArray("nodes") ?: JSONArray(), steps, currentLanguageStyle, state.toJson(), generation) { result ->
                        if (generation != taskGeneration || taskCancelled) return@plan
                        result.onSuccess { acceptPlan(it, steps, step + 1, null) }
                            .onFailure { setTaskBusy(false); setState("Ollie paused safely") }
                    }
                }, 400)
                return
            }
            setTaskBusy(false)
            setState("I couldn’t find that control")
            addActivity("Ollie paused", "That control wasn’t visible on the current screen")
            return
        }
        val generation = taskGeneration
        if (service == null) {
            setTaskBusy(false); setState("Cannot verify without screen access"); return
        }
        coordinator.observe(generation) {
            val verified = service.verifyAction(plan, before, expectedPackage, clickVersion, expectedBounds)
            if (!coordinator.isCurrent(generation) || taskCancelled) return@observe
            if (!verified) {
                setTaskBusy(false); setState("Action could not be verified")
                addActivity("Ollie paused", "Check the current screen before continuing.")
                return@observe
            }
            completeVerifiedAction(plan, steps, step, tuple, before)
        }
    }

    private fun completeVerifiedAction(plan: JSONObject, steps: JSONArray, step: Int, tuple: String, before: JSONObject?) {
        if (taskShowMe) {
            guidedNext = null
            hideSpotlight()
            follow.clear()
            voiceCapture?.stop()
            voiceCapture = null
            voiceTurnActive = false
            stopAudio()
        }
        val action = plan.optString("action")
        goalState?.completedSubgoals?.add("step_${step + 1}")
        steps.put(JSONObject().put("action", action).put("target_text", plan.optString("target_text")).put("input_text", plan.optString("input_text")).put("key", tuple).put("reasoning_short", plan.optString("reasoning_short")))
        addActivity(actionActivity(plan), "Step ${step + 1} of your request")
        if (plan.optBoolean("is_terminal")) {
            finishedReply = true
            if (action == "search_youtube" && plan.optBoolean("auto_play_first")) {
                playFirstThenFinish(taskGeneration, 0, plan.optString("query"))
            } else {
                setTaskBusy(false)
                setState("All set")
                speakText(GoalPhrases.completion(currentGoal, currentLanguage, currentLanguageStyle), taskGeneration)
            }
            return
        }
        if (step >= 17) {
            setTaskBusy(false)
            setState("Paused safely")
            return
        }
        setState("Thinking…")
        val generation = taskGeneration
        waitForWindowChange(before, generation, 0) { nextSnapshot ->
            if (nextSnapshot == null) {
                setTaskBusy(false); setState("Screen didn’t change")
                addActivity("Ollie paused", "Open the next screen and try again")
                return@waitForWindowChange
            }
            val activeService = OllieAccessibilityService.current()
            if (activeService == null) { setTaskBusy(false); setState("Turn on access"); return@waitForWindowChange }
            BackendClient.plan(baseUrl, currentGoal, currentLanguage, nextSnapshot.optString("package"), nextSnapshot.optJSONArray("nodes") ?: JSONArray(), steps, currentLanguageStyle, (goalState?.toJson() ?: JSONObject()).put("turns", conversation.json()), generation) { result ->
                if (generation != taskGeneration) return@plan
                result.onSuccess { next ->
                    if (taskCancelled) return@onSuccess
                    val accepted = keepCallGoalInItsApp(next)
                    acceptPlan(accepted, steps, step + 1, null)
                }.onFailure { setTaskBusy(false); setState("Ollie paused safely"); addActivity("Ollie paused", "The request could not finish right now") }
            }
        }
    }

    private fun actionKey(plan: JSONObject) = TaskProgress.actionKey(
        plan.optString("action"), plan.optString("target_text"), plan.optString("input_text"),
    )

    private fun windowKey(snapshot: JSONObject?) = ScreenIndex.signature(snapshot)

    private fun waitForWindowChange(before: JSONObject?, generation: Long, attempt: Int, callback: (JSONObject?) -> Unit) {
        coordinator.observe(generation) {
            val access = OllieAccessibilityService.current()
            if (access == null) { callback(null); return@observe }
            val changed = kotlinx.coroutines.withTimeoutOrNull(8000) {
                while (true) {
                    if (!coordinator.isCurrent(generation) || taskCancelled) return@withTimeoutOrNull null
                    val snapshot = access.snapshotActiveWindow()
                    if (snapshot.optString("package").isNotBlank() && windowKey(snapshot) != windowKey(before))
                        return@withTimeoutOrNull snapshot
                    val version = access.uiEvents.value
                    kotlinx.coroutines.withTimeoutOrNull(250) { access.uiEvents.first { it != version } }
                }
                @Suppress("UNREACHABLE_CODE")
                null
            }
            if (!coordinator.isCurrent(generation) || taskCancelled) return@observe
            if (changed != null) callback(changed)
            else {
                val state = goalState
                if (state != null && state.recoveryCount < 2 && state.canStep()) {
                    state.recoveryCount++
                    retryActionKey = history.optJSONObject(history.length() - 1)?.optString("key")
                    callback(access.snapshotActiveWindow())
                } else callback(null)
            }
        }
    }

    private fun playFirstThenFinish(generation: Long, attempt: Int, query: String) {
        handler.postDelayed({
            if (generation != taskGeneration || taskCancelled) return@postDelayed
            val youtube = OllieAccessibilityService.current()
            if (youtube?.tapFirstYoutubeResult(query) == true) {
                coordinator.observe(generation) {
                    val player = youtube.awaitScreen(5000) {
                        val screen = youtube.snapshotActiveWindow()
                        screen.optString("package") == "com.google.android.youtube" &&
                            ScreenIndex.indexed(screen).any { it.resourceId.contains("player_view") ||
                                it.description.equals("Pause", true) }
                    }
                    if (!coordinator.isCurrent(generation) || taskCancelled) return@observe
                    setTaskBusy(false)
                    if (!player) { setState("Please check YouTube playback"); return@observe }
                    setState("All set")
                    addActivity("Opened YouTube player", "From your search for $query")
                }
            } else if (attempt < 19) playFirstThenFinish(generation, attempt + 1, query)
            else { setTaskBusy(false); setState("Open the first video to continue") }
        }, 500)
    }

    private fun showConfirmation(plan: JSONObject) {
        val generation = taskGeneration
        confirmationView?.let { runCatching { windowManager?.removeView(it) } }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(20))
            setBackgroundColor(0xFFFDFBF7.toInt())
            elevation = dp(12).toFloat()
        }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        heading.addView(ImageView(this).apply {
            setImageResource(R.drawable.ollie_plushie)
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
            setOnClickListener {
                if (generation != taskGeneration || taskCancelled) return@setOnClickListener
                pendingAction = null
                PendingActionController.clear()
                removeConfirmation()
                setTaskBusy(false)
                setState("Cancelled")
                addActivity("Cancelled this step", "No action was taken")
            }
        })
        buttons.addView(Button(this).apply {
            text = "Yes, do it"
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply { setColor(0xFF2563EB.toInt()); cornerRadius = dp(16).toFloat() }
            setOnClickListener {
                if (generation != taskGeneration || taskCancelled) return@setOnClickListener
                val pending = PendingActionController.current() ?: pendingAction?.let { JSONObject(it.toString()) }
                removeConfirmation()
                if (pending == null) {
                    setTaskBusy(false)
                    setState("Ready")
                    return@setOnClickListener
                }
                if (pending.optString("action") == "ask_confirmation") {
                    pendingAction = null
                    PendingActionController.clear()
                    setTaskBusy(false)
                    setState("I need a visible action to continue safely")
                    addActivity("Sensitive request reviewed", "No action was taken")
                    return@setOnClickListener
                }
                if (pending.optString("action") == "done") {
                    pendingAction = null
                    PendingActionController.clear()
                    setTaskBusy(false)
                    setState("No action was taken. Open the right screen first.")
                    addActivity("Sensitive request reviewed", "Ollie needs a visible action before it can continue")
                    return@setOnClickListener
                }
                executeConfirmedAction(pending, attempt = 0, generation = generation)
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

    private fun continuePlanAfterConfirmation(snapshot: JSONObject, nextHistory: JSONArray, generation: Long) {
        if (generation != taskGeneration || taskCancelled) return
        val service = OllieAccessibilityService.current() ?: run { setTaskBusy(false); setState("Done"); return }
        handler.postDelayed({
            if (generation != taskGeneration || taskCancelled) return@postDelayed
            val current = service.snapshotActiveWindow()
            BackendClient.plan(baseUrl, currentGoal, currentLanguage, current.optString("package"), current.optJSONArray("nodes") ?: JSONArray(), nextHistory, currentLanguageStyle, (goalState?.toJson() ?: JSONObject()).put("turns", conversation.json()), generation) { result ->
                if (generation != taskGeneration || taskCancelled) return@plan
                result.onSuccess { response ->
                    acceptPlan(response, nextHistory, 0, null)
                }.onFailure {
                    if (generation == taskGeneration && !taskCancelled) { setTaskBusy(false); setState("Paused safely") }
                }
            }
        }, 900)
    }

    private fun executeConfirmedAction(pending: JSONObject, attempt: Int, generation: Long) {
        if (generation != taskGeneration || taskCancelled) return
        follow.clear()
        voiceCapture?.stop()
        voiceCapture = null
        voiceTurnActive = false
        stopAudio()
        if (goalState?.intent == "place_call") conversation.turns.clear()
        val service = OllieAccessibilityService.current()
        val succeeded = service?.executeProposedAction(pending, userConfirmed = true) == true
        if (generation != taskGeneration || taskCancelled) return
        if (succeeded) {
            pendingAction = null
            PendingActionController.clear()
            if (pending.optBoolean("is_terminal")) { setTaskBusy(false); setState("All set"); addActivity("Completed your confirmed action"); return }
        addActivity("Sensitive step approved", "You confirmed this action")
            setState("Done")
            if (currentGoal.isNotBlank()) {
                val snapshot = OllieAccessibilityService.current()?.snapshotActiveWindow()
                val nextHistory = JSONArray(history.toString()).put(JSONObject().put("action", pending.optString("action")).put("target_text", pending.optString("target_text")).put("confirmed", true))
                if (snapshot != null) continuePlanAfterConfirmation(snapshot, nextHistory, generation)
            } else setTaskBusy(false)
        } else if (attempt < 2 && !pending.optBoolean("requires_confirmation")) {
            handler.postDelayed({
                if (generation == taskGeneration && !taskCancelled) executeConfirmedAction(pending, attempt + 1, generation)
            }, 250)
        } else {
            pendingAction = null
            PendingActionController.clear()
            setTaskBusy(false)
            setState("Could not complete")
            addActivity("Ollie paused", "That control wasn’t visible on the current screen")
        }
    }

    private fun removeConfirmation() {
        confirmationView?.let { runCatching { windowManager?.removeView(it) } }
        confirmationView = null
    }

    private fun cancelCurrentTask() {
        taskCancelled = true
        follow.clear()
        conversation.turns.clear()
        guidedNext = null
        lastSpoken = ""
        coordinator.interrupt()
        goalState = null
        currentGoal = ""
        history = JSONArray()
        retryActionKey = null
        hideSpotlight()
        hidePointer()
        voiceCapture?.stop(); voiceCapture = null; voiceTurnActive = false
        pendingAction = null
        PendingActionController.clear()
        setTaskBusy(false)
        stopRecorder(delete = true)
        stopAudio()
        removeConfirmation()
        setState("Stopped")
        addActivity("You stopped the current Ollie task")
    }

    private fun readScreen() {
        if (taskBusy || speaking || recorder != null) return
        taskCancelled = false
        val snapshot = OllieAccessibilityService.current()?.snapshotActiveWindow()
        if (snapshot == null) {
            setState("Turn on access")
            return
        }
        setTaskBusy(true)
        setState("Reading…")
        val nodes = snapshot.optJSONArray("nodes") ?: JSONArray()
        BackendClient.plan(baseUrl, "Read this screen aloud in simple language. Do not tap or change anything.", currentLanguage, snapshot.optString("package"), nodes, JSONArray()) { result ->
            result.onSuccess { plan ->
                if (taskCancelled) return@onSuccess
                val message = plan.optString("spoken_reply", "I can’t summarize this screen yet.")
                BackendClient.synthesize(baseUrl, message, currentLanguage.takeUnless { it == "unknown" } ?: "hi-IN") { audio ->
                    if (!taskCancelled) {
                        setTaskBusy(false)
                        audio.onSuccess { playWav(it); setState("Speaking…") }.onFailure { setState("Could not speak") }
                    }
                }
            }.onFailure { setTaskBusy(false); setState("Could not read screen") }
        }
    }

    private fun actionLabel(plan: JSONObject): String {
        val target = plan.optString("target_text").takeUnless { it.isBlank() || it == "null" } ?: "control"
        return when (plan.optString("action")) {
            "type" -> "Filling $target"
            "scroll" -> "Scrolling $target"
            else -> "Tapping $target"
        }.take(36)
    }

    private fun hidePointer() {
        val view = pointer ?: return
        pointer = null
        view.dispose()
        runCatching { windowManager?.removeView(view) }
    }

    private suspend fun glideTo(bounds: Rect, label: String, generation: Long): Boolean =
        suspendCancellableCoroutine { continuation ->
            val manager = windowManager
            val anchor = bubble
            if (manager == null || anchor == null || !coordinator.isCurrent(generation)) {
                continuation.resume(false)
                return@suspendCancellableCoroutine
            }
            hidePointer()
            setState("Acting…")
            stagePill?.transcript = label
            val position = IntArray(2)
            anchor.getLocationOnScreen(position)
            val start = PointF(position[0] + anchor.width / 2f, position[1] + anchor.height / 2f)
            val view = OlliePointerView(this, start, bounds, label)
            val params = visualWindowParams()
            try {
                manager.addView(view, params)
                pointer = view
                continuation.invokeOnCancellation { handler.post { if (pointer === view) hidePointer() } }
                view.post {
                    if (continuation.isActive && pointer === view) view.glide {
                        if (continuation.isActive) continuation.resume(true)
                    }
                }
            } catch (_: Exception) {
                if (continuation.isActive) continuation.resume(false)
            }
        }

    private fun visualWindowParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { alpha = 0.75f }

    private fun rippleAndDismiss() {
        val view = pointer ?: return
        view.tapRipple()
        handler.postDelayed({ if (pointer === view) hidePointer() }, 420)
    }

    private fun showSpotlight(bounds: android.graphics.Rect) {
        hideSpotlight()
        val view = SpotlightView(this, bounds)
        val params = visualWindowParams()
        runCatching { windowManager?.addView(view, params); spotlight = view }

    }

    private fun hideSpotlight() {
        spotlight?.let { runCatching { windowManager?.removeView(it) } }
        spotlight = null
    }

    private fun speakText(text: String, generation: Long) {
        if (taskCancelled || generation != taskGeneration || !TaskProgress.shouldSpeak(text, lastSpoken)) return
        stopAudio()
        lastSpoken = text.trim()
        var session: VoicePlayback? = null
        val playback = VoicePlayback(baseUrl, text, currentLanguage,
            onStarted = {
                if (streamPlayback === session && generation == taskGeneration) {
                    speaking = true
                    if (!taskBusy) setState("Speaking…")
                }
            },
            onFinished = { played ->
                if (streamPlayback === session && generation == taskGeneration) {
                    streamPlayback = null
                    speaking = false
                    if (!played) {
                        BackendClient.synthesize(baseUrl, text, currentLanguage) { result ->
                            if (!taskCancelled && generation == taskGeneration && lastSpoken == text.trim()) result.getOrNull()?.let { playWav(it) }
                        }
                    } else afterSpeech(generation)
                }
            })
        session = playback
        streamPlayback = playback
        playback.start()
    }

    private fun playReplyOnce(text: String, bytes: ByteArray) {
        val normalized = text.trim()
        if (!TaskProgress.shouldSpeak(normalized, lastSpoken)) return
        lastSpoken = normalized
        playWav(bytes)
    }

    private fun playWav(bytes: ByteArray) {
        stopAudio()
        runCatching {
            val file = File(cacheDir, "ollie-reply.wav").apply { writeBytes(bytes) }
            val generation = taskGeneration
            val player = MediaPlayer()
            audioPlayer = player
            speaking = true
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener {
                it.release(); audioPlayer = null; speaking = false
                speakingAnimator?.cancel(); speakingAnimator = null
                micLockedUntil = android.os.SystemClock.elapsedRealtime() + 400
                file.delete()
                afterSpeech(generation)
            }
            player.setOnErrorListener { mediaPlayer, _, _ ->
                mediaPlayer.release(); audioPlayer = null; speaking = false
                speakingAnimator?.cancel(); speakingAnimator = null
                micLockedUntil = android.os.SystemClock.elapsedRealtime() + 400
                file.delete(); true
            }
            player.setOnPreparedListener {
                if (audioPlayer !== it) return@setOnPreparedListener
                it.start()
                if (!finishedReply) setState("Speaking…")
                val image = bubble?.getChildAt(0) as? ImageView
                image?.let { mascot ->
                    speakingAnimator?.cancel()
                    speakingAnimator = ObjectAnimator.ofFloat(mascot, View.SCALE_Y, 0.94f, 1.04f).apply { duration = 210; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start() }
                }
            }
            player.prepareAsync()
        }.onFailure { speaking = false; micLockedUntil = android.os.SystemClock.elapsedRealtime() + 600; setState("Audio unavailable") }
    }

    private fun stopAudio() {
        streamPlayback?.stop(); streamPlayback = null
        if (speaking) micLockedUntil = android.os.SystemClock.elapsedRealtime() + 400
        runCatching { audioPlayer?.stop() }
        runCatching { audioPlayer?.release() }
        audioPlayer = null
        speakingAnimator?.cancel()
        speakingAnimator = null
        speaking = false
    }

    private fun stopRecorder(delete: Boolean) {
        recorder?.let { runCatching { it.stop() }; runCatching { it.reset(); it.release() } }
        recorder = null
        if (delete) recordingFile?.delete()
        recordingFile = null
    }

    private fun setState(value: String) {
        val stage = when {
            value.startsWith("Paused safely") || value.startsWith("Ollie paused safely") -> TaskStage.PAUSED
            else -> TaskStage.fromState(value)
        }
        if (stage != null) {
            stagePill?.show(stage)
            if (stage != TaskStage.LISTENING) stagePill?.transcript = ""
            if (stage in setOf(TaskStage.FINISHED, TaskStage.PAUSED, TaskStage.NEEDS_HELP, TaskStage.INTERRUPTED)) {
                val shown = stagePill
                handler.postDelayed({
                    if (shown === stagePill && !taskBusy && !voiceTurnActive && !speaking) shown?.visibility = View.GONE
                }, 3000)
            }
        } else if (value == "Ready") {
            stagePill?.visibility = View.GONE
        } else if (!taskBusy && value !in setOf("Speaking…")) {
            stagePill?.show(TaskStage.NEEDS_HELP)
            stagePill?.transcript = value
        }
        val mascot = bubble?.getChildAt(0) as? AnimatedOllieView
        mascot?.expression = when {
            speaking -> "speaking"
            value.startsWith("Listening…") -> "listening"
            value == "Thinking…" || value == "Waking Ollie up…" -> "thinking"
            else -> "idle"
        }
        bubble?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFFF7FCFF.toInt())
            setStroke(dp(if (mascot?.expression == "listening") 3 else 2), if (mascot?.expression == "listening") 0xFF38BDF8.toInt() else 0xFF81C8EA.toInt())
        }
        stateLabel?.text = value
        stateLabel?.visibility = View.GONE
        handler.postDelayed({ if (stateLabel?.text == value && !value.startsWith("Listening…") && value !in setOf("Thinking…", "Your choice", "Speaking…")) stateLabel?.visibility = View.GONE }, 2_500)
    }

    private fun actionPreview(plan: JSONObject): String {
        val action = plan.optString("action")
        val target = plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
        val input = plan.optString("input_text").takeUnless { it.isBlank() || it == "null" }
        return when {
            action == "type" && input != null -> "Type: “$input”${target?.let { " into $it" } ?: ""}"
            action == "open_app" -> "Open ${target ?: appName(plan.optString("package_name"))}"
            action == "open_url" -> "Open ${plan.optString("url")}"
            action == "search_youtube" -> "Search YouTube for ${plan.optString("query")}"
            action == "web_search" -> "Search the web for ${plan.optString("query")}"
            action == "ask_confirmation" -> plan.optString("spoken_reply", "Continue with the sensitive step?")
            action == "done" && plan.optBoolean("requires_confirmation") -> "Review this sensitive request"
            target != null -> "${action.replaceFirstChar { it.titlecase(Locale.getDefault()) }} “$target”"
            else -> action.replaceFirstChar { it.titlecase(Locale.getDefault()) }
        }
    }

    private fun actionActivity(plan: JSONObject): String {
        val action = plan.optString("action")
        val target = plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
        return when (action) {
            "open_app" -> "Opened ${target ?: appName(plan.optString("package_name"))}"
            "open_url" -> "Opened ${Uri.parse(plan.optString("url")).host ?: "website"} in Chrome"
            "search_youtube" -> "Searched YouTube for ${plan.optString("query")}"
            "web_search" -> "Searched the web for ${plan.optString("query")}"
            "tap" -> if (target?.contains("search", true) == true) "Opened search" else "Navigated the screen"
            "type" -> "Entered a search or form field"
            "scroll" -> "Moved through the screen"
            "done" -> doneActivity(currentGoal)
            else -> "Helped with your request"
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

    private fun addActivity(line: String, subtitle: String = "Ollie helped with a task") {
        if (line.isBlank() || line.contains("ask confirmation", true) || line.contains("could not safely find", true) || line.contains("voice request could not", true)) return
        val prefs = getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE)
        val current = runCatching { JSONArray(prefs.getString("activity_log", "[]").orEmpty()) }.getOrElse { JSONArray() }
        val updated = JSONArray().put(JSONObject().put("title", cleanActivity(line)).put("subtitle", cleanActivity(subtitle)).put("timestamp", System.currentTimeMillis()))
        for (index in 0 until minOf(4, current.length())) current.optJSONObject(index)?.let(updated::put)
        prefs.edit().putString("activity_log", updated.toString()).apply()
    }

    private fun cleanActivity(text: String): String = Regex("com\\.[A-Za-z0-9_.]+|org\\.[A-Za-z0-9_.]+").replace(text, "the app").replace("ask_confirmation", "Needs your okay").take(90)

    private fun setTaskBusy(value: Boolean) {
        if (!value) handler.postDelayed({ if (!taskBusy && !speaking && !voiceTurnActive && goalState?.awaitingAnswerFor == null) { voiceCapture?.stop(); voiceCapture = null } }, 5000)
        taskBusy = value
        if (value && stagePill?.visibility != View.VISIBLE) stagePill?.show(TaskStage.WAITING)
    }

    private fun executeNativeAction(plan: JSONObject): Boolean {
        val action = plan.optString("action")
        val intent = when (action) {
            "open_url" -> {
                val raw = plan.optString("url").trim()
                if (raw.isBlank() || raw == "null") return false
                val url = if (raw.startsWith("https://", true) || raw.startsWith("http://", true)) raw else "https://$raw"
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    val target = plan.optString("package_name")
                    if (target.isNotBlank() && target != "null" && packageManager.getLaunchIntentForPackage(target) != null) setPackage(target)
                }
            }
            "search_youtube", "web_search" -> {
                val query = plan.optString("query").trim()
                if (query.isBlank() || query == "null") return false
                val url = if (action == "search_youtube") "https://www.youtube.com/results?search_query=${Uri.encode(query)}" else "https://www.google.com/search?q=${Uri.encode(query)}"
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    if (action == "search_youtube" && packageManager.getLaunchIntentForPackage("com.google.android.youtube") != null) setPackage("com.google.android.youtube")
                }
            }
            "open_app" -> {
                val requested = plan.optString("package_name").takeUnless { it.isBlank() || it == "null" } ?: plan.optString("target_text")
                val resolved = OllieAccessibilityService.current()?.resolveLauncherPackage(requested) ?: resolveAppPackage(requested) ?: return false
                packageManager.getLaunchIntentForPackage(resolved)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ?: runCatching {
                        val dialer = packageManager.resolveActivity(
                            Intent(Intent.ACTION_DIAL, Uri.parse("tel:")),
                            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
                        )?.activityInfo?.packageName
                        if (resolved == dialer) Intent(Intent.ACTION_DIAL, Uri.parse("tel:")).setPackage(resolved)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else null
                    }.getOrNull()
                    ?: return false
            }
            else -> return false
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { startActivity(intent); true }.getOrDefault(false)
    }

    private fun resolveAppPackage(requested: String): String? = AppResolution(this).resolve(requested)

    private fun updateDismissTarget(rawX: Float, rawY: Float) {
        val manager = windowManager ?: return
        if (dismissTarget == null) {
            val target = TextView(this).apply {
                text = "×"
                textSize = 30f
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xAA64748B.toInt()) }
                alpha = 0f
            }
            val params = WindowManager.LayoutParams(dp(64), dp(64), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = dp(32) }
            runCatching { manager.addView(target, params) }.onSuccess { dismissTarget = target; dismissTargetParams = params; target.animate().alpha(1f).setDuration(140).start() }
        }
        val centerX = resources.displayMetrics.widthPixels / 2f
        val targetActive = rawY >= resources.displayMetrics.heightPixels - dp(140) && abs(rawX - centerX) <= dp(70)
        dismissTarget?.apply {
            scaleX = if (targetActive) 1.2f else 1f
            scaleY = scaleX
            (background as? GradientDrawable)?.setColor(if (targetActive) 0xFFEF4444.toInt() else 0xAA64748B.toInt())
        }
        if (targetActive != dismissHover) bubble?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        dismissHover = targetActive
    }

    private fun isOverDismissTarget(rawX: Float, rawY: Float): Boolean = rawY >= resources.displayMetrics.heightPixels - dp(140) && abs(rawX - resources.displayMetrics.widthPixels / 2f) <= dp(70)

    private fun hideDismissTarget() {
        dismissTarget?.let { runCatching { windowManager?.removeView(it) } }
        dismissTarget = null
        dismissTargetParams = null
        dismissHover = false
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
        private const val CHANNEL_ID = "ollie_voice_helper"
        private const val NOTIFICATION_ID = 58
        @Volatile var isRunning: Boolean = false
            private set
    }
}
