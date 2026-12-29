package ai.ollie.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import java.util.Locale

internal enum class DraftField { RECIPIENT, SUBJECT, BODY }

internal object DraftFields {
    private val terms = mapOf(
        DraftField.RECIPIENT to listOf("to", "recipient", "recipients", "email address", "address", "प्रति", "प्राप्तकर्ता", "பெறுநர்", "కు"),
        DraftField.SUBJECT to listOf("subject", "विषय", "विषयवस्तु", "தலைப்பு", "విషయం", "વિષય", "বিষয়", "വിഷയം", "ವಿಷಯ", "ਵਿਸ਼ਾ"),
        DraftField.BODY to listOf("body", "message", "compose email", "email body", "संदेश", "मैसेज", "विवरण", "செய்தி", "సందేశం", "સંદેશ", "বার্তা", "സന്ദേശം", "ಸಂದೇಶ", "ਸੁਨੇਹਾ"),
    )
    fun select(nodes: List<IndexedNode>, role: DraftField): IndexedNode? {
        val words = terms.getValue(role)
        val ranked = nodes.filter { it.editable && it.visible && it.enabled }.map { node ->
            val labels = listOf(node.hint, node.description).map { it.trim().lowercase(Locale.ROOT) }
            val idWords = node.resourceId.substringAfterLast('/').replace(Regex("([a-z])([A-Z])"), "$1_$2")
                .lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
            val score = when {
                labels.any { it in words } -> 3
                words.any { it.length > 2 && it in idWords } -> 2
                else -> 0
            }
            node to score
        }.filter { it.second > 0 }
        val max = ranked.maxOfOrNull { it.second } ?: return null
        return ranked.filter { it.second == max }.map { it.first }.singleOrNull()
    }

    fun complete(nodes: List<IndexedNode>, recipient: String, subject: String?, body: String?): Boolean {
        if (!recipientVisible(nodes, recipient)) return false
        return listOf(DraftField.SUBJECT to subject, DraftField.BODY to body).all { (role, expected) ->
            expected.isNullOrBlank() || select(nodes, role)?.let { NodeMatching.verifiedType(expected, it.text) } == true
        }
    }

    fun recipientVisible(nodes: List<IndexedNode>, value: String): Boolean = nodes.any { node ->
        val context = (node.resourceId + " " + node.description + " " + node.hint).lowercase(Locale.ROOT)
        val acceptedField = node.editable && !node.focused && select(nodes, DraftField.RECIPIENT)?.id == node.id &&
            NodeMatching.verifiedType(value, node.text)
        val chip = !node.editable && node.labels.any { label ->
            if (value.contains("@")) EmailAddress.candidates(label).any { EmailAddress.normalize(it)?.equals(value, true) == true }
            else label.trim().equals(value, true) || label.trim().equals("Remove " + value, true)
        } && listOf("recipient", "chip", "remove", "प्राप्तकर्ता").any { context.contains(it) }
        acceptedField || chip
    }
}

internal sealed class DraftResult {
    data object Complete : DraftResult()
    data class NeedInput(val field: String, val prompt: String) : DraftResult()
    data class Blocked(val message: String) : DraftResult()
}

internal class UniversalEmailDraft(
    private val context: Context, private val access: OllieAccessibilityService, private val goal: GoalState,
    private val current: () -> Boolean,
    private val beforeAction: suspend (android.graphics.Rect, String) -> Boolean = { _, _ -> true },
    private val stage: (String) -> Unit,
    private val awaitEmail: suspend (String?, (org.json.JSONObject) -> Boolean) -> Boolean,
) {
    private fun nodes() = ScreenIndex.indexed(access.snapshotActiveWindow())
    private suspend fun waitFor(timeout: Long, predicate: () -> Boolean): Boolean {
        stage("Waiting…")
        val remaining = (GoalState.MAX_MILLIS - (System.currentTimeMillis() - goal.startedAt)).coerceAtLeast(0)
        return access.awaitScreen(minOf(timeout, remaining)) { current() && predicate() }
    }

    private suspend fun reveal(role: DraftField): Boolean {
        if (waitFor(1500) { DraftFields.select(nodes(), role) != null }) return true
        for (direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            if (!current() || !goal.takeStep()) return false
            val snapshot = access.snapshotActiveWindow()
            val scroll = ScreenIndex.indexed(snapshot).filter { it.scrollable }.singleOrNull() ?: return false
            val live = access.liveTarget(scroll.id) ?: return false
            val before = ScreenIndex.signature(snapshot)
            if (!live.performAction(direction)) continue
            if (!waitFor(1500) { ScreenIndex.signature(access.snapshotActiveWindow()) != before }) return false
            if (DraftFields.select(nodes(), role) != null) return true
        }
        return false
    }

    private suspend fun fill(role: DraftField, value: String): Boolean {
        if (value.isBlank()) return true
        if (!reveal(role)) return false
        val field = DraftFields.select(nodes(), role) ?: return false
        if (NodeMatching.verifiedType(value, field.text)) return true
        if (!goal.takeStep() || !current()) return false
        val initial = access.liveTarget(field.id) ?: return false
        val bounds = android.graphics.Rect().also(initial::getBoundsInScreen)
        if (bounds.isEmpty || !beforeAction(bounds, "Filling " + role.name.lowercase()) || !current()) return false
        val live = access.liveTarget(field.id) ?: return false
        stage("Acting…")
        live.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        live.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        })
        if (waitFor(1500) {
            access.liveTarget(field.id, true)?.let { NodeMatching.verifiedType(value, it.text?.toString().orEmpty()) } == true
        }) return true
        if (!current()) return false
        val fresh = access.liveTarget(field.id, true) ?: return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val previous = runCatching { clipboard.primaryClip }.getOrNull()
        try {
            clipboard.setPrimaryClip(ClipData.newPlainText("Ollie", value))
            fresh.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, fresh.text?.length ?: 0)
            })
            fresh.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            return waitFor(1500) {
                access.liveTarget(field.id, true)?.let { NodeMatching.verifiedType(value, it.text?.toString().orEmpty()) } == true
            }
        } finally {
            if (runCatching { clipboard.primaryClip?.getItemAt(0)?.text?.toString() == value }.getOrDefault(false)) {
                if (previous != null) runCatching { clipboard.setPrimaryClip(previous) }
                else if (Build.VERSION.SDK_INT >= 28) runCatching { clipboard.clearPrimaryClip() }
            }
        }
    }

    suspend fun run(): DraftResult {
        val raw = goal.slots["to"].orEmpty()
        val email = EmailAddress.normalize(raw)
        if (raw.contains("@") && email == null) {
            return if (goal.askOnce("to_email")) DraftResult.NeedInput("to_email", "Please confirm the email address.")
                else DraftResult.Blocked("The email address is still unclear.")
        }
        if (raw.isBlank()) return if (goal.askOnce("to")) DraftResult.NeedInput("to", "Who is the email for?")
            else DraftResult.Blocked("Please provide a recipient.")
        val resolver = AppResolution(context)
        val handlers = resolver.emailHandlers()
        val explicit = goal.targetPackage
        if (explicit != null && explicit !in handlers) return DraftResult.Blocked("The selected app cannot open email drafts.")
        val selected = explicit ?: resolver.defaultEmail()
        if (selected == null && handlers.isEmpty()) return DraftResult.Blocked("No email app is available.")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", email.orEmpty(), null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (selected != null) intent.setPackage(selected)
        intent.putExtra(Intent.EXTRA_EMAIL, if (email != null) arrayOf(email) else emptyArray<String>())
        goal.slots["subject"]?.let { intent.putExtra(Intent.EXTRA_SUBJECT, it) }
        goal.slots["body"]?.let { intent.putExtra(Intent.EXTRA_TEXT, it) }
        val previousScreen = ScreenIndex.signature(access.snapshotActiveWindow())
        if (!goal.takeStep() || !current() || !access.mayAct()) return DraftResult.Blocked("Task stopped.")
        stage("Opening email draft…")
        val launch = if (selected == null) Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else intent
        if (!runCatching { context.startActivity(launch); true }.getOrDefault(false)) return DraftResult.Blocked("Could not open the email app.")
        var foreground: String? = null
        if (!awaitEmail(selected) { snapshot ->
            foreground = snapshot.optString("package").takeIf { it in handlers && (selected == null || it == selected) }
            foreground != null && ScreenIndex.signature(snapshot) != previousScreen &&
                (DraftFields.select(ScreenIndex.indexed(snapshot), DraftField.RECIPIENT) != null ||
                 DraftFields.recipientVisible(ScreenIndex.indexed(snapshot), email ?: raw))
        }) return DraftResult.Blocked("The selected email app did not open.")
        goal.targetPackage = foreground
        val pkg = foreground
        fun sameApp() = access.snapshotActiveWindow().optString("package") == pkg
        if (!sameApp()) return DraftResult.Blocked("The email app changed.")
        val recipient = email ?: raw
        if (!DraftFields.recipientVisible(nodes(), recipient)) {
            val field = DraftFields.select(nodes(), DraftField.RECIPIENT)
            if (field == null) return DraftResult.Blocked("The recipient could not be verified on screen.")
            if (!fill(DraftField.RECIPIENT, recipient)) return DraftResult.Blocked("Could not verify the recipient field.")
            if (!goal.takeStep() || !current()) return DraftResult.Blocked("Task stopped.")
            val suggestion = nodes().filter { !it.editable && it.clickable && it.labels.any { label -> label.equals(recipient, true) } }.singleOrNull()
            if (suggestion != null) access.liveTarget(suggestion.id)?.let { access.clickTarget(it) }
            else DraftFields.select(nodes(), DraftField.SUBJECT)?.let { access.liveTarget(it.id)?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
            if (!waitFor(3000) { sameApp() && DraftFields.recipientVisible(nodes(), recipient) })
                return DraftResult.Blocked("Please confirm the recipient in the email app.")
        }
        for ((role, value) in listOf(DraftField.SUBJECT to goal.slots["subject"], DraftField.BODY to goal.slots["body"])) {
            if (!sameApp() || !fill(role, value.orEmpty())) return DraftResult.Blocked("Could not verify the draft field.")
        }
        if (!waitFor(1800) {
            val final = access.snapshotActiveWindow()
            current() && final.optString("package") == pkg && DraftFields.complete(
                ScreenIndex.indexed(final), recipient, goal.slots["subject"], goal.slots["body"])
        }) return DraftResult.Blocked("Please check the recipient, subject and body in the draft.")
        return DraftResult.Complete
    }
}
