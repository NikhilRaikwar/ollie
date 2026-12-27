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

class OllieAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        currentService = this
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
        if (event != null) {
            val sequence = mutableUiEvents.value + 1
            if (event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED) {
                val source = event.source
                val bounds = Rect()
                source?.getBoundsInScreen(bounds)
                if (!bounds.isEmpty) lastClick = ClickObservation(sequence, event.packageName?.toString().orEmpty(), bounds)
            }
            mutableUiEvents.value = sequence
        }
    }

    override fun onInterrupt() = Unit

    fun navigate(action: String): Boolean = when (action) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        else -> false
    }

    private val screenIndex = ScreenIndex()
    fun snapshotActiveWindow(): JSONObject = runCatching { screenIndex.snapshot(rootInActiveWindow) }.getOrElse { screenIndex.snapshot(null) }

    internal fun bindTarget(plan: JSONObject, editable: Boolean = false): String? {
        val id = plan.optString("target_node_id").takeUnless { it.isBlank() || it == "null" }
        val label = plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
        val bound = screenIndex.bind(rootInActiveWindow, id, label, editable)
            ?: if (plan.optString("action") == "scroll" && id == null && label == null) {
                ScreenIndex.indexed(snapshotActiveWindow()).filter { it.scrollable }.singleOrNull()?.id
            } else null
        if (bound == null) return null
        plan.put("target_node_id", bound)
        return bound
    }

    internal fun recordedTarget(id: String): IndexedNode? = screenIndex.recorded(id)

    internal fun liveTarget(id: String, afterAction: Boolean = false): AccessibilityNodeInfo? =
        screenIndex.live(rootInActiveWindow, id, afterAction)

    fun boundsForProposedAction(plan: JSONObject): Rect? {
        val id = bindTarget(plan, plan.optString("action") == "type") ?: return null
        val node = liveTarget(id) ?: return null
        return Rect().also(node::getBoundsInScreen).takeUnless { it.isEmpty }
    }

    /** Executes a backend proposal only when its confirmation flag has been cleared by an explicit user choice. */
    fun executeProposedAction(plan: JSONObject, userConfirmed: Boolean): Boolean {
        return runCatching { executeLive(plan, userConfirmed) }.getOrDefault(false)
    }

    private fun executeLive(plan: JSONObject, userConfirmed: Boolean): Boolean {
        val action = plan.optString("action")
        if (action == "ask_confirmation" || action == "done") return false
        if (plan.optBoolean("requires_confirmation") && !userConfirmed) return false

        if (action == "back" || action == "home") return navigate(action)

        if (action == "open_app") {
            val requestedApp = plan.optString("package_name").takeUnless { it.isBlank() || it == "null" }
                ?: plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
                ?: return false
            val packageName = resolveLauncherPackage(requestedApp) ?: return false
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
        val root = rootInActiveWindow ?: return false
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
                val field = target ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (field?.isEditable != true) return false
                val input = plan.optString("input_text").takeUnless { it == "null" } ?: return false
                field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                field.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT,
                    Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, input) },
                )
                true // The caller verifies the text and can try paste if needed.
            }
            "scroll" -> {
                val direction = plan.optString("direction")
                val actionId = if (direction == "up" || direction == "left") AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                (target ?: root).performAction(actionId)
            }
            else -> false
        }
    }

    fun resolveLauncherPackage(requested: String): String? = AppResolution(this).resolve(requested)

    /** On YouTube search results, tap the first actual video item from a fresh window snapshot. */
    fun tapFirstYoutubeResult(query: String? = null): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != "com.google.android.youtube") return false
        val wanted = query.orEmpty().lowercase(java.util.Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 1 && it !in setOf("song", "music", "video", "gaana", "गाना") }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val candidates = mutableListOf<Pair<AccessibilityNodeInfo, String>>()
        while (queue.isNotEmpty() && candidates.size < 60) {
            val node = queue.removeFirst()
            val text = listOfNotNull(node.text?.toString(), node.contentDescription?.toString()).joinToString(" ").trim()
            val lower = text.lowercase(java.util.Locale.ROOT)
            val bounds = Rect().also(node::getBoundsInScreen)
            val looksLikeVideo = node.isVisibleToUser && node.isEnabled && !node.isEditable && !Guard.blocked(lower) && !Guard.confirm(lower) && text.length > 12 && !lower.startsWith("shorts") && !lower.contains("filter") &&
                !lower.contains("sponsored") && !lower.contains("advertisement") && !lower.contains("subscribe") &&
                bounds.height() > 55 && (node.isClickable || node.parent?.isClickable == true) &&
                (wanted.isEmpty() || wanted.any { lower.contains(it) })
            if (looksLikeVideo) candidates += node to text
            for (index in 0 until node.childCount) node.getChild(index)?.let(queue::addLast)
        }
        // The first visible clickable title/card is deterministic; there is no blind scroll fallback.
        return candidates.firstOrNull()?.first?.let { clickTarget(it) } ?: false
    }

    internal fun clickTarget(node: AccessibilityNodeInfo?, approved: Boolean = false): Boolean {
        var candidate = node ?: return false
        repeat(5) {
            val label = listOf(candidate.text, candidate.contentDescription, candidate.viewIdResourceName).joinToString(" ")
            if (Guard.blocked(label) || (!approved && Guard.confirm(label))) return false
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
