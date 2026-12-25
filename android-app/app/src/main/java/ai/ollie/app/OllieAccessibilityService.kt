package ai.ollie.app

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject

class OllieAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    fun requestPlan(
        spokenGoal: String,
        languageCode: String = "hi-IN",
        callback: (Result<JSONObject>) -> Unit,
    ) {
        val tree = snapshotActiveWindow()
        BackendClient.planNextAction(spokenGoal, tree, languageCode, callback)
    }

    fun snapshotActiveWindow(): JSONObject {
        val root = rootInActiveWindow ?: return JSONObject().put("nodes", JSONArray())
        val nodes = JSONArray()
        appendNode(root, nodes, 0, 120)
        return JSONObject()
            .put("package", root.packageName?.toString().orEmpty())
            .put("window", root.className?.toString().orEmpty())
            .put("nodes", nodes)
    }

    /** Runs only a backend-proposed action. The UI must pass userConfirmed=true after an explicit tap. */
    fun executeConfirmedAction(response: JSONObject, userConfirmed: Boolean): Boolean {
        val plan = if (response.has("plan")) response.optJSONObject("plan") ?: return false else response
        val action = plan.optString("action")
        if (action == "ask_confirmation" || action == "done") return false
        val target = plan.optString("target").takeUnless { it.isBlank() || it == "null" }
        val text = plan.optString("text").takeUnless { it.isBlank() || it == "null" }
        val guardedText = listOfNotNull(target, text, plan.optString("reason")).joinToString(" ")
        if (SENSITIVE_ACTION.containsMatchIn(guardedText) && !userConfirmed) return false

        val root = rootInActiveWindow ?: return false
        return when (action) {
            "tap" -> findTarget(root, target)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
            "type" -> {
                val field = findTarget(root, target) ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                val input = text ?: return false
                field?.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT,
                    Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, input) },
                ) ?: false
            }
            "scroll" -> {
                val direction = if (plan.optString("direction") == "up" || plan.optString("direction") == "left") {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                }
                (findTarget(root, target) ?: root).performAction(direction)
            }
            else -> false
        }
    }

    private fun appendNode(node: AccessibilityNodeInfo, output: JSONArray, depth: Int, limit: Int) {
        if (output.length() >= limit || depth > 20) return
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val resource = node.viewIdResourceName.orEmpty()
        val sensitiveField = node.isPassword || resource.contains("password", ignoreCase = true) || resource.contains("otp", ignoreCase = true)
        output.put(
            JSONObject()
                .put("text", if (sensitiveField) "[private field]" else node.text?.toString().orEmpty().take(240))
                .put("description", if (sensitiveField) "" else node.contentDescription?.toString().orEmpty().take(240))
                .put("resource_id", resource.take(180))
                .put("class_name", node.className?.toString().orEmpty().take(120))
                .put("clickable", node.isClickable)
                .put("focusable", node.isFocusable)
                .put("editable", node.isEditable)
                .put("bounds", JSONArray().put(bounds.left).put(bounds.top).put(bounds.right).put(bounds.bottom)),
        )
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            appendNode(child, output, depth + 1, limit)
            child.recycle()
            if (output.length() >= limit) break
        }
    }

    private fun findTarget(root: AccessibilityNodeInfo, target: String?): AccessibilityNodeInfo? {
        if (target.isNullOrBlank()) return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val label = listOfNotNull(current.text?.toString(), current.contentDescription?.toString(), current.viewIdResourceName)
                .joinToString(" ")
            if (label.contains(target, ignoreCase = true)) return current
            for (index in 0 until current.childCount) current.getChild(index)?.let(queue::addLast)
        }
        return null
    }

    companion object {
        private val SENSITIVE_ACTION = Regex(
            "\\b(send|message|pay|payment|transfer|upi|otp|verification code|submit|purchase|place order)\\b|" +
                "मैसेज|संदेश|भेज|भुगतान|पैसे|पेमेंट|ट्रांसफर|ओटीपी|" +
                "செய்தி|அனுப்பு|பணம்|கட்டணம்|பரிமாற்ற|ஒடிபி|" +
                "సందేశం|పంపు|చెల్లింపు|డబ్బు|ఓటీపీ|" +
                "ಸಂದೇಶ|ಕಳುಹಿಸು|ಪಾವತಿ|ಹಣ|ಒಟಿಪಿ|" +
                "বার্তা|পাঠাও|পেমেন্ট|টাকা|ওটিপি|" +
                "સંદેશ|મોકલો|ચુકવણી|પૈસા|ઓટીપી|" +
                "സന്ദേശം|അയക്ക|പണമടയ്ക്ക|പണം|ഒടിപി|" +
                "ਸੁਨੇਹਾ|ਭੇਜੋ|ਭੁਗਤਾਨ|ਪੈਸੇ|ਓਟੀપી|" +
                "ବାର୍ତ୍ତା|ପଠାଅ|ଦେୟ|ଟଙ୍କା|ଓଟିପି|" +
                "پیغام|بھیج|ادائیگی|رقم|او ٹی پی",
            RegexOption.IGNORE_CASE,
        )
    }
}
