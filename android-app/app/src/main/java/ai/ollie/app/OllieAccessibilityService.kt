package ai.ollie.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    fun snapshotActiveWindow(): JSONObject {
        val root = rootInActiveWindow ?: return JSONObject().put("package", "").put("nodes", JSONArray())
        val nodes = JSONArray()
        appendMeaningfulNodes(root, nodes, 0)
        return JSONObject()
            .put("package", root.packageName?.toString().orEmpty())
            .put("window", root.className?.toString().orEmpty())
            .put("nodes", nodes)
    }

    /** Executes a backend proposal only when its confirmation flag has been cleared by an explicit user choice. */
    fun executeProposedAction(plan: JSONObject, userConfirmed: Boolean): Boolean {
        val action = plan.optString("action")
        if (action == "ask_confirmation" || action == "done") return false
        if (plan.optBoolean("requires_confirmation") && !userConfirmed) return false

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

        // Always read the live root after a confirmation sheet closes. Accessibility nodes
        // from an earlier snapshot may have gone stale while the user was deciding.
        val root = rootInActiveWindow ?: return false
        val targetId = plan.optString("target_node_id").takeUnless { it.isBlank() || it == "null" }
        val targetText = plan.optString("target_text").takeUnless { it.isBlank() || it == "null" }
        val targetBounds = plan.optJSONArray("target_bounds")
        val target = findTarget(root, targetId, targetText, targetBounds)
        return when (action) {
            "tap" -> clickTarget(target)
            "type" -> {
                val field = target ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (field?.isEditable != true) return false
                val input = plan.optString("input_text").takeUnless { it == "null" } ?: return false
                field?.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT,
                    Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, input) },
                ) ?: false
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
        if (output.length() >= 60 || depth > 20) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val resourceId = node.viewIdResourceName.orEmpty()
        val privateField = node.isPassword || resourceId.contains("password", true) || resourceId.contains("otp", true) || resourceId.contains("pin", true)
        val text = if (privateField) "[private field]" else node.text?.toString().orEmpty().take(180)
        val description = if (privateField) "" else node.contentDescription?.toString().orEmpty().take(180)
        val useful = text.isNotBlank() || description.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable
        if (useful && output.length() < 60) {
            output.put(
                JSONObject()
                    .put("id", resourceId.take(160))
                    .put("text", text)
                    .put("contentDescription", description)
                    .put("className", node.className?.toString().orEmpty().take(100))
                    .put("clickable", node.isClickable)
                    .put("editable", node.isEditable)
                    .put("scrollable", node.isScrollable)
                    .put("bounds", JSONArray().put(rect.left).put(rect.top).put(rect.right).put(rect.bottom)),
            )
        }
        for (index in 0 until node.childCount) {
            if (output.length() >= 60) break
            val child = node.getChild(index) ?: continue
            appendMeaningfulNodes(child, output, depth + 1)
            child.recycle()
        }
    }

    private fun findTarget(root: AccessibilityNodeInfo, targetId: String?, targetText: String?, targetBounds: JSONArray?): AccessibilityNodeInfo? {
        if (targetId.isNullOrBlank() && targetText.isNullOrBlank() && (targetBounds == null || targetBounds.length() < 4)) return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        val candidates = ArrayList<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val nodeId = node.viewIdResourceName.orEmpty()
            val label = listOfNotNull(node.text?.toString(), node.contentDescription?.toString()).joinToString(" ")
            val idMatch = !targetId.isNullOrBlank() && (nodeId.equals(targetId, true) || nodeId.endsWith(":id/$targetId", true))
            val textMatch = !targetText.isNullOrBlank() && label.contains(targetText, ignoreCase = true)
            if (idMatch || textMatch) return node
            candidates.add(node)
            for (index in 0 until node.childCount) node.getChild(index)?.let(queue::addLast)
        }
        if (targetBounds == null || targetBounds.length() < 4) return null
        val expected = Rect(targetBounds.optInt(0), targetBounds.optInt(1), targetBounds.optInt(2), targetBounds.optInt(3))
        if (expected.isEmpty) return null
        return candidates
            .map { node -> node to Rect().also(node::getBoundsInScreen) }
            .filter { (_, bounds) -> !bounds.isEmpty && Rect.intersects(bounds, expected) }
            .minByOrNull { (_, bounds) ->
                val dx = (bounds.centerX() - expected.centerX()).toLong()
                val dy = (bounds.centerY() - expected.centerY()).toLong()
                dx * dx + dy * dy
            }?.first
    }

    private fun resolveLauncherPackage(requested: String): String? {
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
                (target == "phone" && (packageName.contains("dialer", true) || packageName.contains("phone", true)))
        }?.activityInfo?.packageName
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
