package ai.ollie.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import java.util.ArrayDeque

internal enum class FormField { RECIPIENT, SUBJECT, BODY, SEARCH, MESSAGE }

internal fun OllieAccessibilityService.visibleNodes(): List<AccessibilityNodeInfo> {
    val root = rootInActiveWindow ?: return emptyList()
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    val result = mutableListOf<AccessibilityNodeInfo>()
    queue.add(root)
    while (queue.isNotEmpty() && result.size < 500) {
        val node = queue.removeFirst()
        result.add(node)
        for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
    }
    return result.filter { it.isVisibleToUser && it.isEnabled }
}

internal fun AccessibilityNodeInfo.formLabel(): String = listOfNotNull(
    text?.toString(), contentDescription?.toString(),
    if (Build.VERSION.SDK_INT >= 26) hintText?.toString() else null,
).joinToString(" ")

internal fun OllieAccessibilityService.formField(role: FormField): AccessibilityNodeInfo? {
    val words = when (role) {
        FormField.RECIPIENT -> listOf("recipient", "to", "compose_to", "email address")
        FormField.SUBJECT -> listOf("subject")
        FormField.BODY -> listOf("compose_body", "message body", "email body", "body", "compose_message")
        FormField.SEARCH -> listOf("search_src_text", "search", "search contacts")
        FormField.MESSAGE -> listOf("entry", "message", "type a message")
    }
    return visibleNodes().filter { it.isEditable }.map { node ->
        val id = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase()
        val hint = if (Build.VERSION.SDK_INT >= 26) node.hintText?.toString().orEmpty().lowercase() else ""
        val desc = node.contentDescription?.toString().orEmpty().lowercase()
        val score = words.maxOf { word ->
            when {
                id == word || hint == word || desc == word -> 5
                id.contains(word) && word.length > 2 -> 3
                hint.contains(word) || desc.contains(word) -> if (word.length > 2) 2 else 0
                else -> 0
            }
        }
        node to score
    }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
}

internal fun OllieAccessibilityService.tapVisible(labels: List<String>, exact: Boolean = false, editable: Boolean = false): Boolean {
    val candidates = visibleNodes().filter { it.isEditable == editable }.map { node ->
        val label = node.formLabel().trim().lowercase()
        val id = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase()
        val score = labels.maxOf { value ->
            val term = value.trim().lowercase()
            when {
                term.isEmpty() -> 0
                label == term || id == term -> 4
                !exact && (label.contains(term) || id.contains(term)) -> 2
                else -> 0
            }
        }
        node to score
    }.filter { it.second > 0 }.sortedByDescending { it.second }
    for ((node, _) in candidates) if (tapFormNode(node)) return true
    return false
}

internal fun OllieAccessibilityService.tapFormNode(node: AccessibilityNodeInfo): Boolean {
    var current: AccessibilityNodeInfo? = node
    repeat(5) {
        val item = current ?: return false
        if (item.isClickable && item.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        current = item.parent
    }
    return false
}

internal fun OllieAccessibilityService.fieldContains(role: FormField, value: String): Boolean {
    if (role == FormField.RECIPIENT && recipientCommitted(value)) return true
    val field = formField(role) ?: return false
    return GoalState.matchesValue(value, field.text?.toString().orEmpty())
}

internal suspend fun OllieAccessibilityService.fillFormField(role: FormField, value: String): Boolean {
    if (fieldContains(role, value)) return true
    val field = formField(role) ?: return false
    field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
    field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
    })
    delay(180)
    if (fieldContains(role, value)) return true
    val fresh = formField(role) ?: return false
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val previous = runCatching { clipboard.primaryClip }.getOrNull()
    return try {
        clipboard.setPrimaryClip(ClipData.newPlainText("Ollie", value))
        fresh.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        fresh.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, fresh.text?.length ?: 0)
        })
        fresh.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        delay(180)
        fieldContains(role, value)
    } finally {
        if (previous != null && runCatching { clipboard.primaryClip?.getItemAt(0)?.text?.toString() == value }.getOrDefault(false)) {
            runCatching { clipboard.setPrimaryClip(previous) }
        } else if (previous == null && Build.VERSION.SDK_INT >= 28) {
            runCatching { if (clipboard.primaryClip?.getItemAt(0)?.text?.toString() == value) clipboard.clearPrimaryClip() }
        }
    }
}

internal fun OllieAccessibilityService.recipientCommitted(value: String): Boolean =
    visibleNodes().any { !it.isEditable && GoalState.matchesValue(value, it.formLabel()) &&
        (it.viewIdResourceName.orEmpty().contains("chip", true) ||
         it.viewIdResourceName.orEmpty().contains("recipient", true) ||
         it.contentDescription?.toString()?.contains(value, true) == true) }

internal fun OllieAccessibilityService.commitRecipient(value: String): Boolean {
    if (recipientCommitted(value)) return true
    if (tapVisible(listOf(value), exact = true)) return true
    if (tapContact(value)) return true
    val field = formField(FormField.RECIPIENT) ?: return false
    if (Build.VERSION.SDK_INT >= 30 && field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return true
    return false
}

internal fun OllieAccessibilityService.tapContact(value: String): Boolean {
    val candidate = visibleNodes().filter { !it.isEditable && GoalState.matchesValue(value, it.text?.toString().orEmpty()) }
        .minByOrNull { it.text?.length ?: Int.MAX_VALUE } ?: return false
    return tapFormNode(candidate)
}

internal fun OllieAccessibilityService.hasContactSuggestion(value: String): Boolean =
    visibleNodes().any { !it.isEditable && GoalState.matchesValue(value, it.text?.toString().orEmpty()) }

internal fun OllieAccessibilityService.hasVisibleLabel(labels: List<String>): Boolean =
    visibleNodes().any { node ->
        val label = node.formLabel().lowercase()
        val id = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase()
        labels.any { label == it.lowercase() || id == it.lowercase() }
    }

internal fun OllieAccessibilityService.chatMatches(value: String): Boolean =
    visibleNodes().any { node ->
        val id = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase()
        !node.isEditable && (id.contains("conversation_contact") || id.contains("contact_name") ||
            id.contains("toolbar_title") || id == "conversation_name") &&
            GoalState.matchesValue(value, node.formLabel())
    }
