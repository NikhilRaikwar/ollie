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
        if (!clicked && ScreenIndex.signature(snapshotActiveWindow()) == previous) return false
    }
    if (action == "type" && id != null) {
        fun matches() = requeryTarget(id, old, editable = true)?.let {
            NodeMatching.verifiedType(input, it.text?.toString().orEmpty())
        } == true
        if (!awaitScreen(1800) { matches() }) return false
        if (plan.optBoolean("submit_search")) {
            val context = listOfNotNull(old?.resourceId, old?.hint, old?.description).joinToString(" ")
            if (!PlannerScreen.search.containsMatchIn(context)) return false
            fun results(): Boolean {
                val snapshot = snapshotActiveWindow()
                if (snapshot.optString("package") != before?.optString("package")) return false
                val key = input.substringBefore(" ").trim()
                return key.isNotBlank() && ScreenIndex.indexed(snapshot).any { n ->
                    !n.editable && n.labels.any { it.contains(key, true) && it.contains('.') }
                }
            }
            if (awaitScreen(750) { results() }) return true
            if (Build.VERSION.SDK_INT >= 30) {
                val field = requeryTarget(id, old, editable = true) ?: return false
                if (!mayAct() || field.protectedControl() || !field.isFocused || !matches()) return false
                field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
            return awaitScreen(4500) { results() }
        }
        return true
    }
    if (action == "tap" && before != null && old?.checkable != true) {
        val label = plan.optString("target_text")
        val launch = plan.optString("expected_launch").takeIf { it.isNotBlank() && it != "null" }
        if (launch != null) return awaitScreen(6000) { liveScreen().matchesLaunch(launch) }
        if (plan.optBoolean("is_terminal") || Outcome.document(label)) {
            val initial = ScreenIndex.context(before)
            return awaitScreen(6500) {
                val snapshot = snapshotActiveWindow()
                ScreenIndex.signature(snapshot) != previous &&
                    Outcome.reached(label, initial, ScreenIndex.context(snapshot), ScreenIndex.indexed(snapshot))
            }
        }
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
        val ui = ScreenIndex.context(current)
        !ui.loading && !ui.chooser && ui.pkg.isNotBlank() && ScreenIndex.signature(current) != previous
    }
    return verified
}

internal suspend fun OllieAccessibilityService.writeDraft(target: DraftTarget, value: String): Boolean {
    val id = target.match(liveScreen())?.id ?: return false
    val field = liveTarget(id) ?: return false
    if (!field.isEditable || field.protectedControl() || Shield.active) return false
    val args = android.os.Bundle().apply {
        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
    }
    if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
    return awaitScreen(1800) { target.match(liveScreen(), value) != null }
}

/** Rebind to the fresh accessibility tree when Android replaces nodes after a UI transition. */
internal fun OllieAccessibilityService.requeryTarget(
    id: String,
    previous: IndexedNode?,
    editable: Boolean = false,
): AccessibilityNodeInfo? {
    liveTarget(id, afterAction = true)?.takeIf { it.isVisibleToUser && it.isEnabled }?.let { return it }
    val prior = previous ?: recordedTarget(id) ?: return null
    val snapshot = snapshotActiveWindow()
    if (!sameWindow(id, snapshot)) return null
    val current = ScreenIndex.indexed(snapshot)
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
        mayAct() && slider.refresh() && (slider.rangeInfo?.current ?: range.current) < range.current
    }
}
