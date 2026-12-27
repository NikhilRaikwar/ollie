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

    private val mutableUiEvents = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val uiEvents: kotlinx.coroutines.flow.StateFlow<Long> = mutableUiEvents
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event != null) mutableUiEvents.value = mutableUiEvents.value + 1
    }

    override fun onInterrupt() = Unit

    fun navigate(action: String): Boolean = when (action) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        else -> false
    }

    fun snapshotActiveWindow(): JSONObject {
        val root = rootInActiveWindow ?: return JSONObject().put("package", "").put("nodes", JSONArray())
        val nodes = JSONArray()
        appendMeaningfulNodes(root, nodes, 0)
        return JSONObject()
            .put("package", root.packageName?.toString().orEmpty())
            .put("window", root.className?.toString().orEmpty())
            .put("nodes", nodes)
    }

    fun boundsForProposedAction(plan: JSONObject): Rect? {
        val root = rootInActiveWindow ?: return null
        val target = findTarget(root,
            plan.optString("target_node_id").takeUnless { it.isBlank() || it == "null" },
            plan.optString("target_text").takeUnless { it.isBlank() || it == "null" },
            plan.optJSONArray("target_bounds")) ?: return null
        val bounds = Rect()
        target.getBoundsInScreen(bounds)
        return bounds.takeUnless { it.isEmpty }
    }

    /** Executes a backend proposal only when its confirmation flag has been cleared by an explicit user choice. */
    fun executeProposedAction(plan: JSONObject, userConfirmed: Boolean): Boolean {
        val action = plan.optString("action")
        if (action == "ask_confirmation" || action == "done") return false
        if (plan.optBoolean("requires_confirmation") && !userConfirmed) return false

        if (action == "back") return navigate("back")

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
        val targetId = plan.optString("target_node_id").takeUnless { it.isBlank() || it == "null" }
        val targetText = plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
        val targetBounds = plan.optJSONArray("target_bounds")
        val target = findTarget(root, targetId, targetText, targetBounds, action == "type")
        return when (action) {
            "tap" -> clickTarget(target)
            "type" -> {
                val field = target ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (field?.isEditable != true) return false
                val input = plan.optString("input_text").takeUnless { it == "null" } ?: return false
                val changed = field?.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT,
                    Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, input) },
                ) ?: false
                if (changed && plan.optBoolean("submit_search") && android.os.Build.VERSION.SDK_INT >= 30) {
                    field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
                changed
            }
            "scroll" -> {
                val direction = plan.optString("direction")
                val actionId = if (direction == "up" || direction == "left") AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                (target ?: root).performAction(actionId)
            }
            else -> false
        }
    }

    private fun appendMeaningfulNodes(node: AccessibilityNodeInfo, output: JSONArray, depth: Int) {
        if (output.length() >= 100 || depth > 20) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val resourceId = node.viewIdResourceName.orEmpty()
        val privateField = node.isPassword || resourceId.contains("password", true) || resourceId.contains("otp", true) || resourceId.contains("pin", true)
        val text = if (privateField) "[private field]" else node.text?.toString().orEmpty().take(180)
        val description = if (privateField) "" else node.contentDescription?.toString().orEmpty().take(180)
        val hint = if (android.os.Build.VERSION.SDK_INT >= 26 && !privateField) node.hintText?.toString().orEmpty().take(120) else ""
        val useful = hint.isNotBlank() || text.isNotBlank() || description.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable
        if (useful && output.length() < 100) {
            output.put(
                JSONObject()
                    .put("id", resourceId.take(160))
                    .put("text", text)
                    .put("contentDescription", description)
                    .put("className", node.className?.toString().orEmpty().take(100))
                    .put("hint", hint).put("focused", node.isFocused).put("visible", node.isVisibleToUser).put("enabled", node.isEnabled)
                    .put("clickable", node.isClickable)
                    .put("editable", node.isEditable)
                    .put("scrollable", node.isScrollable)
                    .put("bounds", JSONArray().put(rect.left).put(rect.top).put(rect.right).put(rect.bottom)),
            )
        }
        for (index in 0 until node.childCount) {
            if (output.length() >= 100) break
            val child = node.getChild(index) ?: continue
            appendMeaningfulNodes(child, output, depth + 1)
            child.recycle()
        }
    }

    private fun findTarget(root: AccessibilityNodeInfo, targetId: String?, targetText: String?, targetBounds: JSONArray?, preferEditable: Boolean = false): AccessibilityNodeInfo? {
        if (targetId.isNullOrBlank() && targetText.isNullOrBlank() && (targetBounds == null || targetBounds.length() < 4)) return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        val candidates = mutableListOf<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root)
        while (queue.isNotEmpty() && candidates.size < 500) {
            val node = queue.removeFirst()
            val id = node.viewIdResourceName.orEmpty()
            val label = node.formLabel().trim().lowercase()
            val target = targetText?.trim()?.lowercase().orEmpty()
            val idMatch = !targetId.isNullOrBlank() && (id.equals(targetId, true) || id.endsWith(":id/$targetId", true))
            val score = when {
                idMatch -> 100
                target.isNotEmpty() && label == target -> 70
                target.length >= 4 && label.contains(target) -> 35
                else -> 0
            }
            if (node.isVisibleToUser && node.isEnabled) {
                val bounds = Rect().also(node::getBoundsInScreen)
                val expected = if (targetBounds != null && targetBounds.length() >= 4)
                    Rect(targetBounds.optInt(0), targetBounds.optInt(1), targetBounds.optInt(2), targetBounds.optInt(3)) else null
                val overlap = expected != null && !bounds.isEmpty && Rect.intersects(bounds, expected)
                if (score > 0 || overlap) {
                    val role = if (preferEditable && node.isEditable) 20 else if (!preferEditable && node.isClickable) 10 else 0
                    candidates += node to (score + role + if (overlap) 5 else 0)
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
        }
        return candidates.maxByOrNull { it.second }?.first
    }

    fun resolveLauncherPackage(requested: String): String? {
        val raw = requested.trim()
        if (raw.matches(Regex("(?:com|org)\\.[A-Za-z0-9_.]+"))) {
            return packageManager.getLaunchIntentForPackage(raw)?.let { raw }
        }
        val normalized = normalizeLabel(raw)
        val aliases = mapOf(
            "youtube" to setOf("youtube", "yt"),
            "whatsapp" to setOf("whatsapp", "whats app"),
            "instagram" to setOf("instagram", "insta"),
            "settings" to setOf("settings", "phone settings"),
            "chrome" to setOf("chrome", "google chrome"),
            "calculator" to setOf("calculator", "calc"),
            "camera" to setOf("camera", "photo camera"),
            "phone" to setOf("phone", "dialer", "telephone"),
            "files" to setOf("files", "file manager", "my files", "google files", "vivo file manager", "documents"),
            "gallery" to setOf("gallery", "photos", "google photos"),
            "messages" to setOf("messages", "messaging", "sms"),
            "digilocker" to setOf("digilocker", "digi locker"),
        )
        val target = aliases.entries.firstOrNull { (_, names) -> names.any { normalized == it || normalized.contains(it) } }?.key ?: normalized
        val launcher = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val matches = packageManager.queryIntentActivities(launcher, 0)
        return matches.firstOrNull { info ->
            val label = normalizeLabel(info.loadLabel(packageManager).toString())
            val packageName = info.activityInfo.packageName
            label == target || label.contains(target) || target.contains(label) ||
                (target == "youtube" && packageName == "com.google.android.youtube") ||
                (target == "whatsapp" && packageName == "com.whatsapp") ||
                (target == "instagram" && packageName == "com.instagram.android") ||
                (target == "chrome" && packageName in setOf("com.android.chrome", "com.chrome.beta")) ||
                (target == "calculator" && packageName.contains("calculator", true)) ||
                (target == "camera" && packageName.contains("camera", true)) ||
                (target == "phone" && (packageName.contains("dialer", true) || packageName.contains("phone", true))) ||
                (target == "files" && (packageName.contains("documentsui", true) || packageName.contains("file", true))) ||
                (target == "gallery" && (packageName.contains("gallery", true) || packageName.contains("photos", true))) ||
                (target == "messages" && (packageName.contains("messaging", true) || packageName.contains("messages", true))) ||
                (target == "digilocker" && packageName.contains("digilocker", true))
        }?.activityInfo?.packageName
    }

    /** On YouTube search results, tap the first actual video item from a fresh window snapshot. */
    fun tapFirstYoutubeResult(): Boolean {
        val root = rootInActiveWindow ?: return false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val candidates = mutableListOf<Pair<AccessibilityNodeInfo, String>>()
        while (queue.isNotEmpty() && candidates.size < 60) {
            val node = queue.removeFirst()
            val text = listOfNotNull(node.text?.toString(), node.contentDescription?.toString()).joinToString(" ").trim()
            val lower = text.lowercase(java.util.Locale.ROOT)
            val bounds = Rect().also(node::getBoundsInScreen)
            val looksLikeVideo = text.length > 12 && !lower.startsWith("shorts") && !lower.contains("filter") &&
                !lower.contains("sponsored") && !lower.contains("advertisement") && !lower.contains("subscribe") &&
                bounds.height() > 55 && (node.isClickable || node.parent?.isClickable == true)
            if (looksLikeVideo) candidates += node to text
            for (index in 0 until node.childCount) node.getChild(index)?.let(queue::addLast)
        }
        // The first visible clickable title/card is deterministic; there is no blind scroll fallback.
        return candidates.firstOrNull()?.first?.let(::clickTarget) ?: false
    }

    private fun normalizeLabel(value: String): String = value.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun clickTarget(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        var candidate: AccessibilityNodeInfo? = node
        repeat(5) {
            if (candidate == null) return@repeat
            if (candidate!!.isClickable && candidate!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            candidate = candidate!!.parent
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return false
        val x = (bounds.left + bounds.right) / 2f
        val y = (bounds.top + bounds.bottom) / 2f
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 90)).build()
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile private var currentService: OllieAccessibilityService? = null
        fun current(): OllieAccessibilityService? = currentService
    }
}
