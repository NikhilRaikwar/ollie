package ai.ollie.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/** Runs against a disposable emulator. No permissions granted and no voice or document submitted. */
class DeviceChecks : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    private fun find(text: String): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 15000
        while (SystemClock.elapsedRealtime() < deadline) {
            val root = uiAutomation.rootInActiveWindow
            if (root?.packageName == targetContext.packageName) {
                val queue = ArrayDeque<AccessibilityNodeInfo>()
                queue.add(root)
                while (queue.isNotEmpty()) {
                    val node = queue.removeFirst()
                    if (node.isVisibleToUser && (node.text?.toString() == text ||
                            node.contentDescription?.toString() == text)) return node
                    for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
                }
            }
            SystemClock.sleep(150)
        }
        error("Missing UI control: $text")
    }

    private fun tap(label: String) {
        var node: AccessibilityNodeInfo? = find(label)
        while (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        error("No clickable parent for $label")
    }

    override fun onStart() {
        val result = Bundle()
        val status = runCatching {
            val intent = Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val activity = startActivitySync(intent)
            try {
                find("Home")
                val screen = ScreenIndex().snapshot(uiAutomation.rootInActiveWindow)
                check(screen.getString("package") == "ai.ollie.app")
                check(ScreenIndex.indexed(screen).any { it.labels.contains("Scan & Explain") })
                tap("Scan & Explain")
                find("Gallery / PDF")
                tap("Explain a screenshot")
                find("Explain one screenshot?")
                tap("Cancel")
                find("Gallery / PDF")
                tap("Home")
                find("Wake Ollie")
                result.putString("stream", "PASS: live screen, tab navigation, screenshot consent and cancel, return home")
            } finally {
                runOnMainSync { activity.finish() }
            }
        }
        status.exceptionOrNull()?.let { result.putString("stream", it.stackTraceToString().take(1600)) }
        finish(if (status.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }
}
