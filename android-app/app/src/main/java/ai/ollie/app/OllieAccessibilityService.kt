package ai.ollie.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque

internal fun AccessibilityNodeInfo.protectedControl(): Boolean = runCatching {
    if (isPassword) return true
    val id = viewIdResourceName?.substringAfterLast('/').orEmpty()
    if (ScreenPolicy.protectedField(false, inputType, id)) return true
    if (android.os.Build.VERSION.SDK_INT >= 34 && isAccessibilityDataSensitive) return true
    ScreenPolicy.protectedLabel(listOf(hintText, contentDescription).joinToString(" "))
}.getOrDefault(true)

class OllieAccessibilityService : AccessibilityService() {
    private var stoppingForBanking = false

    // Stop reads immediately while Android unbinds this service.
    internal fun pauseForBanking() {
        stoppingForBanking = true
        screenIndex.clear()
        lastClick = null
        PendingActionController.clear()
        disableSelf()
    }

    private var windowClass = ""
    private var windowPackage = ""
    private fun block() {
        if (stoppingForBanking) return
        Shield.update(true)
        getSharedPreferences("ollie_preferences", MODE_PRIVATE).edit().putBoolean("banking_stopped", true).apply()
        ScanSpeaker.stop()
        stopService(android.content.Intent(this, FloatingMascotOverlayService::class.java))
        runCatching { pauseForBanking() }
    }

    // The only gateway to a window root. Never traverse a financial app's controls.
    private fun safeRoot(): AccessibilityNodeInfo? = runCatching {
        if (stoppingForBanking || Shield.active || getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) return null
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return null
        if (ScreenPolicy.paymentScreen(pkg, root.className?.toString().orEmpty()) ||
            (pkg == windowPackage && ScreenPolicy.paymentScreen(pkg, windowClass))) { block(); return null }
        if (ScreenPolicy.privateWindow(root.className?.toString().orEmpty()) || root.protectedControl() || root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.protectedControl() == true ||
            (pkg == windowPackage && ScreenPolicy.privateWindow(windowClass))) return null
        root
    }.getOrNull()

    internal fun liveScreen(): LiveScreen = ScreenIndex.context(snapshotActiveWindow())

    fun mayAct(): Boolean = !Shield.active && safeRoot() != null

    private fun observeWindow(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString().orEmpty()
        val windowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val activity = if (windowChange) event.className?.toString().orEmpty() else ""
        if (ScreenPolicy.paymentScreen(pkg, activity)) {
            // Ignore notifications and background updates from a bank. Check identity only.
            val top = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
            if (top == pkg || (windowChange && top.isNullOrBlank())) block()
            return
        }
        if (!windowChange || pkg.isBlank() || pkg == "android" || pkg == "com.android.systemui" ||
            pkg.contains("inputmethod", true) || pkg.contains("keyboard", true)) return
        windowClass = event.className?.toString().orEmpty()
        windowPackage = pkg
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        stoppingForBanking = false
        currentService = this
        val initial = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (initial != null && ScreenPolicy.banking(initial)) block()
        else {
            getSharedPreferences("ollie_preferences", MODE_PRIVATE).edit().remove("banking_stopped").apply()
            Shield.update(false)
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (currentService === this) currentService = null
        screenIndex.clear()
        lastClick = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (currentService === this) currentService = null
        super.onDestroy()
    }

    internal data class ClickObservation(val sequence: Long, val packageName: String, val bounds: Rect)
    @Volatile internal var lastClick: ClickObservation? = null
        private set
    private val mutableUiEvents = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val uiEvents: kotlinx.coroutines.flow.StateFlow<Long> = mutableUiEvents
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!stoppingForBanking && event != null) {
            observeWindow(event)
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                FloatingMascotOverlayService.setAppForeground(event.packageName?.toString() == packageName)
            }
            if (Shield.active || ScreenPolicy.banking(event.packageName?.toString().orEmpty())) return
            // Keep the banking detector above active. Ignore ordinary click metadata while asleep.
            if (!FloatingMascotOverlayService.isRunning) return
            val sequence = mutableUiEvents.value + 1
            if (event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED) {
                val source = runCatching { event.source }.getOrNull()
                val bounds = Rect()
                runCatching { if (source?.protectedControl() == false) source.getBoundsInScreen(bounds) }
                if (!bounds.isEmpty) lastClick = ClickObservation(sequence, event.packageName?.toString().orEmpty(), bounds)
            }
            mutableUiEvents.value = sequence
        }
    }

    override fun onInterrupt() = Unit

    fun navigate(action: String): Boolean = if (!mayAct()) false else when (action) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        else -> false
    }

    private val screenIndex = ScreenIndex()
    fun snapshotActiveWindow(): JSONObject = runCatching {
        val root = safeRoot() ?: return screenIndex.snapshot(null)
        val pkg = root.packageName.toString()
        val activity = if (pkg == windowPackage) windowClass else ""
        val keyboard = windows.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val dialog = root.window?.let { win ->
            val bounds = Rect().also(win::getBoundsInScreen)
            !bounds.isEmpty && bounds.width() < resources.displayMetrics.widthPixels * 0.93
        } ?: false
        screenIndex.snapshot(root).put("activity", activity).put("keyboard", keyboard).put("dialog", dialog)
    }.getOrElse { screenIndex.snapshot(null) }

    internal fun bindTarget(plan: JSONObject, editable: Boolean = false): String? {
        val id = plan.optString("target_node_id").takeUnless { it.isBlank() || it == "null" }
        val label = plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
        if (id != null && !screenIndex.sameWindow(id, liveScreen())) return null
        val bound = screenIndex.bind(safeRoot(), id, label, editable)
            ?: if (plan.optString("action") == "scroll" && id == null && label == null) {
                ScreenIndex.indexed(snapshotActiveWindow()).filter { it.scrollable }.singleOrNull()?.id
            } else null
        if (bound == null) return null
        plan.put("target_node_id", bound)
        return bound
    }

    internal fun sameWindow(id: String, snapshot: JSONObject) = screenIndex.sameWindow(id, ScreenIndex.context(snapshot))

    internal fun recordedTarget(id: String): IndexedNode? = screenIndex.recorded(id)

    internal fun liveTarget(id: String, afterAction: Boolean = false): AccessibilityNodeInfo? =
        screenIndex.live(safeRoot(), id, afterAction)

    fun boundsForProposedAction(plan: JSONObject): Rect? {
        val id = bindTarget(plan, plan.optString("action") == "type") ?: return null
        val node = liveTarget(id) ?: return null
        return Rect().also(node::getBoundsInScreen).takeUnless { it.isEmpty }
    }

    internal fun dismissBlockingKeyboard(screen: LiveScreen, bounds: Rect, id: String): Boolean = runCatching {
        val target = liveTarget(id) ?: return false
        val covered = windows.any { win ->
            win.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                Rect().also(win::getBoundsInScreen).contains(bounds.centerX(), bounds.centerY())
        }
        if (!Execution.canDismissKeyboard(screen, covered, target.isEditable)) return false
        val fresh = liveScreen()
        screen.sameDestination(fresh) && fresh.keyboard && navigate("back")
    }.getOrDefault(false)

    /** Executes a backend proposal only when its confirmation flag has been cleared by an explicit user choice. */
    fun executeProposedAction(plan: JSONObject, userConfirmed: Boolean): Boolean {
        if (!mayAct()) return false
        return runCatching { executeLive(plan, userConfirmed) }.getOrDefault(false)
    }

    private fun executeLive(plan: JSONObject, userConfirmed: Boolean): Boolean {
        val action = plan.optString("action")
        if (action == "ask_confirmation" || action == "done") return false
        if (plan.optBoolean("requires_confirmation") && !userConfirmed) return false

        if (liveScreen().chooser || Shield.active) return false
        if (action == "back" || action == "home") return navigate(action)
        if (action == "open_app") {
            val requestedApp = plan.optString("package_name").takeUnless { it.isBlank() || it == "null" }
                ?: plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
                ?: return false
            val packageName = resolveLauncherPackage(requestedApp) ?: return false
            if (safeRoot()?.packageName?.toString() == packageName) return true
            val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return false
            launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launch)
            return true
        }

        if (action == "open_url") {
            val rawUrl = plan.optString("url").trim()
            if (rawUrl.isBlank() || rawUrl == "null") return false
            val normalized = if (rawUrl.startsWith("https://", true) || rawUrl.startsWith("http://", true)) rawUrl else "https://$rawUrl"
            val requestedPackage = plan.optString("package_name").takeUnless { it.isBlank() || it == "null" }
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(normalized)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            if (requestedPackage != null && packageManager.getLaunchIntentForPackage(requestedPackage) != null) intent.setPackage(requestedPackage)
            startActivity(intent)
            return true
        }

        if (action == "search_youtube" || action == "web_search") {
            val query = plan.optString("query").trim()
            if (query.isBlank() || query == "null") return false
            val encoded = Uri.encode(query)
            val url = if (action == "search_youtube") "https://www.youtube.com/results?search_query=$encoded" else "https://www.google.com/search?q=$encoded"
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            if (action == "search_youtube" && packageManager.getLaunchIntentForPackage("com.google.android.youtube") != null) {
                intent.setPackage("com.google.android.youtube")
            }
            startActivity(intent)
            return true
        }

        // Always read the live root after a confirmation sheet closes. Accessibility nodes
        // from an earlier snapshot may have gone stale while the user was deciding.
        safeRoot() ?: return false
        val id = if (action in setOf("tap", "type", "scroll"))
            bindTarget(plan, action == "type") else null
        val target = id?.let { liveTarget(it) }
        if (action in setOf("tap", "type", "scroll") && target == null) return false
        return when (action) {
            "tap" -> {
                val label = listOf(target?.text, target?.contentDescription, target?.viewIdResourceName).joinToString(" ")
                !Guard.blocked(label) && (userConfirmed || !Guard.confirm(label)) && clickTarget(target, userConfirmed)
            }
            "type" -> {
                val field = target ?: return false
                if (!field.isEditable || field.protectedControl()) return false
                // Generic planning can search chats but cannot insert messages into a guessed recipient.
                if (ChatMemory.chat(field.packageName?.toString().orEmpty()) &&
                    !listOf(field.viewIdResourceName, field.hintText).any { it.toString().contains("search", true) }) return false
                val input = plan.optString("input_text").takeUnless { it == "null" } ?: return false
                if (!PlannerScreen.safe(input)) return false
                field.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT,
                    Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, input) },
                )
            }
            "scroll" -> {
                val direction = plan.optString("direction")
                val actionId = if (direction == "up" || direction == "left") AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                target?.performAction(actionId) == true
            }
            else -> false
        }
    }

    fun resolveLauncherPackage(requested: String): String? = AppResolution(this).resolve(requested)

    /** On YouTube search results, tap the first actual video item from a fresh window snapshot. */
    fun tapFirstYoutubeResult(query: String? = null): Boolean {
        if (!liveScreen().matchesLaunch("com.google.android.youtube")) return false
        val root = safeRoot() ?: return false
        if (root.packageName?.toString() != "com.google.android.youtube") return false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var top = Int.MAX_VALUE
        var candidate: AccessibilityNodeInfo? = null
        while (queue.isNotEmpty() && ++visited <= 700) {
            val node = queue.removeFirst()
            if (node.protectedControl()) continue
            val bounds = Rect().also(node::getBoundsInScreen)
            if (node.isVisibleToUser && node.isEnabled && !node.isEditable &&
                bounds.top in 0 until top && bounds.height() >= 32 &&
                (node.isClickable || node.parent?.isClickable == true)) {
                val label = listOfNotNull(node.text, node.contentDescription).joinToString(" ").trim()
                val parent = node.parent
                val resource = node.viewIdResourceName.orEmpty() + " " + parent?.viewIdResourceName.orEmpty()
                if (VoiceShortcuts.videoResult(label, resource, query.orEmpty()) &&
                    (parent?.contentDescription.isNullOrBlank() ||
                        !Regex("(?i)sponsored|advertisement|विज्ञापन").containsMatchIn(parent?.contentDescription.toString()))) {
                    candidate = node
                    top = bounds.top
                }
            }
            for (index in 0 until node.childCount) node.getChild(index)?.let(queue::addLast)
        }
        return candidate?.let { clickTarget(it) } ?: false
    }

    internal fun clickTarget(node: AccessibilityNodeInfo?, approved: Boolean = false): Boolean {
        var candidate = node ?: return false
        repeat(5) {
            if (Shield.active || candidate.protectedControl() || !mayAct()) return false
            val label = listOf(candidate.text, candidate.contentDescription, candidate.viewIdResourceName).joinToString(" ")
            if (ScreenPolicy.isSend(label) || Guard.blocked(label) || (!approved && Guard.confirm(label))) return false
            if (candidate.isVisibleToUser && candidate.isEnabled && candidate.isClickable &&
                candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            candidate = candidate.parent ?: return false
        }
        return false
    }

    companion object {
        @Volatile private var currentService: OllieAccessibilityService? = null
        fun current(): OllieAccessibilityService? = currentService
    }
}
