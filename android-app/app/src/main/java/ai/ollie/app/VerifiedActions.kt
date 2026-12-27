package ai.ollie.app

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal suspend fun OllieAccessibilityService.awaitScreen(timeout: Long, predicate: () -> Boolean): Boolean =
    withTimeoutOrNull(timeout) {
        while (true) {
            currentCoroutineContext().ensureActive()
            if (predicate()) return@withTimeoutOrNull true
            val version = uiEvents.value
            withTimeoutOrNull(250) { uiEvents.first { it != version } }
        }
        @Suppress("UNREACHABLE_CODE")
        false
    } ?: false

internal suspend fun OllieAccessibilityService.verifyAction(
    plan: JSONObject, before: JSONObject?, expectedPackage: String?,
    clickVersion: Long? = null, expectedBounds: Rect? = null,
): Boolean {
    val action = plan.optString("action")
    val id = plan.optString("target_node_id").takeUnless { it.isBlank() || it == "null" }
    val old = id?.let { recordedTarget(it) }
    val previous = ScreenIndex.signature(before)
    val input = plan.optString("input_text")
    if (old?.checkable != true && action == "tap" && clickVersion != null && expectedBounds != null) {
        val clickPackage = expectedPackage ?: before?.optString("package")?.takeUnless { it.isBlank() }
        val clicked = awaitScreen(2200) {
            val observation = lastClick ?: return@awaitScreen false
            observation.sequence > clickVersion &&
                (clickPackage == null || observation.packageName == clickPackage) &&
                (Rect.intersects(expectedBounds, observation.bounds) ||
                    expectedBounds.contains(observation.bounds.centerX(), observation.bounds.centerY()) ||
                    observation.bounds.contains(expectedBounds.centerX(), expectedBounds.centerY()))
        }
        if (clicked) return true
    }
    if (action == "type" && id != null) {
        fun matches() = requeryTarget(id, old, editable = true)?.let {
            NodeMatching.verifiedType(input, it.text?.toString().orEmpty())
        } == true
        var typed = awaitScreen(1500) { matches() }
        if (!typed) {
            val field = requeryTarget(id, old, editable = true) ?: return false
            val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val previous = runCatching { clipboard.primaryClip }.getOrNull()
            try {
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Ollie", input))
                field.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, android.os.Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, field.text?.length ?: 0)
                })
                field.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                typed = awaitScreen(1500) { matches() }
            } finally {
                if (runCatching { clipboard.primaryClip?.getItemAt(0)?.text?.toString() == input }.getOrDefault(false)) {
                    if (previous != null) runCatching { clipboard.setPrimaryClip(previous) }
                    else if (Build.VERSION.SDK_INT >= 28) runCatching { clipboard.clearPrimaryClip() }
                }
            }
        }
        if (!typed) return false
        if (plan.optBoolean("submit_search") && Build.VERSION.SDK_INT >= 30) {
            val context = listOfNotNull(old?.resourceId, old?.hint, old?.description).joinToString(" ")
            if (!context.contains("search", true)) return false
            val field = requeryTarget(id, old, editable = true) ?: return false
            val previousSearch = ScreenIndex.signature(snapshotActiveWindow())
            if (!field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return false
            return awaitScreen(6000) { ScreenIndex.signature(snapshotActiveWindow()) != previousSearch }
        }
        return true
    }
    val verified = awaitScreen(if (action in setOf("open_app", "open_url", "search_youtube", "web_search")) 12000 else 6000) {
        if (action == "open_app" && expectedPackage != null)
            return@awaitScreen snapshotActiveWindow().optString("package") == expectedPackage
        if (old?.checkable == true) {
            val node = requeryTarget(id, old) ?: return@awaitScreen false
            val desired = if (plan.has("desired_checked")) plan.optBoolean("desired_checked") else !old.checked!!
            return@awaitScreen node.isCheckable && node.isChecked == desired
        }
        val current = snapshotActiveWindow()
        current.optString("package").isNotBlank() && ScreenIndex.signature(current) != previous
    }
    if (!verified) return false
    if (action == "type" && plan.optBoolean("submit_search") && id != null && Build.VERSION.SDK_INT >= 30) {
        val field = requeryTarget(id, old, editable = true) ?: return false
        val previousSearch = ScreenIndex.signature(snapshotActiveWindow())
        if (!field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return false
        return awaitScreen(6000) { ScreenIndex.signature(snapshotActiveWindow()) != previousSearch }
    }
    return true
}

/** Rebind to the fresh accessibility tree when Android replaces nodes after a UI transition. */
internal fun OllieAccessibilityService.requeryTarget(
    id: String,
    previous: IndexedNode?,
    editable: Boolean = false,
): AccessibilityNodeInfo? {
    liveTarget(id, afterAction = true)?.takeIf { it.isVisibleToUser && it.isEnabled }?.let { return it }
    val prior = previous ?: recordedTarget(id) ?: return null
    val current = ScreenIndex.indexed(snapshotActiveWindow())
    val labels = prior.labels + prior.resourceId.substringAfterLast('/').takeIf { it.isNotBlank() }.orEmpty()
    for (label in labels.distinct().filter { it.isNotBlank() }) {
        val rebound = NodeMatching.resolve(current, null, label, editable) ?: continue
        liveTarget(rebound.id, afterAction = true)?.takeIf { it.isVisibleToUser && it.isEnabled }?.let { return it }
    }
    return null
}


internal suspend fun OllieAccessibilityService.lowerBrightness(): Boolean {
    val id = ScreenIndex.indexed(snapshotActiveWindow()).singleOrNull {
        it.className.endsWith("SeekBar") &&
            (it.resourceId + it.description + it.text).contains("brightness", true)
    }?.id ?: return false
    val slider = liveTarget(id) ?: return false
    val range = slider.rangeInfo ?: return false
    val target = maxOf(range.min, range.current - (range.max - range.min) * 0.1f)
    if (target >= range.current) return false
    val args = android.os.Bundle().apply {
        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, target)
    }
    if (!slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args)) return false
    return awaitScreen(1800) {
        slider.refresh() && (slider.rangeInfo?.current ?: range.current) < range.current
    }
}
