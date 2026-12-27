package ai.ollie.app

import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal sealed class FormResult {
    data object Complete : FormResult()
    data class NeedInput(val field: String, val prompt: String) : FormResult()
    data object ConfirmSend : FormResult()
    data class Blocked(val message: String) : FormResult()
}

internal class GoalFormRunner(
    private val access: OllieAccessibilityService,
    private val goal: GoalState,
    private val language: String,
    private val style: String,
    private val generationCurrent: () -> Boolean,
    private val stage: (String) -> Unit,
) {
    private fun checkCurrent() {
        if (!generationCurrent()) throw kotlinx.coroutines.CancellationException("Task interrupted")
    }

    private suspend fun awaitUi(timeout: Long, predicate: () -> Boolean): Boolean {
        stage("Waiting…")
        val remaining = (GoalState.MAX_MILLIS - (System.currentTimeMillis() - goal.startedAt)).coerceAtLeast(0)
        return withTimeoutOrNull(minOf(timeout, remaining)) {
            while (true) {
                currentCoroutineContext().ensureActive()
                checkCurrent()
                if (predicate()) return@withTimeoutOrNull true
                val version = access.uiEvents.value
                // Some apps do not emit an event for every field update.
                withTimeoutOrNull(250) { access.uiEvents.first { it != version } }
            }
            @Suppress("UNREACHABLE_CODE")
            false
        } ?: false
    }

    private fun action(name: String, operation: () -> Boolean): Boolean {
        checkCurrent()
        if (name in goal.completedSubgoals) return true
        if (!goal.takeStep()) return false
        stage("Acting…")
        if (!operation()) return false
        goal.completedSubgoals.add(name)
        return true
    }

    private suspend fun fill(name: String, role: FormField, value: String): Boolean {
        if (value.isBlank()) return true
        if (goal.filledFields[name] == value && access.fieldContains(role, value)) return true
        checkCurrent()
        if (!goal.takeStep()) return false
        stage("Acting…")
        if (!awaitUi(5000) { access.formField(role) != null }) return false
        var ok = access.fillFormField(role, value)
        if (!ok && goal.recoveryCount < 2) {
            goal.recoveryCount++
            if (awaitUi(1500) { access.formField(role) != null }) ok = access.fillFormField(role, value)
        }
        val visible = if (role == FormField.RECIPIENT && access.recipientCommitted(value)) value else access.formField(role)?.text?.toString().orEmpty()
        if (ok && goal.verified(name, value, visible)) {
            goal.completedSubgoals.add("fill_$name")
            return true
        }
        return false
    }

    private fun prompt(kind: String) = GoalPhrases.text(kind, language, style)

    private fun slot(name: String) = goal.slots[name].orEmpty()
    private fun need(field: String, prompt: String): FormResult =
        if (goal.askOnce(field)) FormResult.NeedInput(field, prompt)
        else FormResult.Blocked("Please choose the recipient on screen, then try again.")

    suspend fun run(): FormResult {
        val isMail = goal.intent == "draft_email" && goal.targetApp.equals("gmail", true)
        val isWhatsApp = goal.targetApp.equals("whatsapp", true) && goal.intent == "send_message"
        if (!isMail && !isWhatsApp) return FormResult.Blocked("This task needs the general planner.")
        val recipient = if (isMail) slot("to") else slot("contact").ifBlank { slot("to") }
        val recipientKey = if (isMail) "to" else "contact"
        if (recipient.isBlank()) return need(recipientKey, prompt(if (isMail) "mail_to" else "message_to"))

        val packageName = if (isMail) "com.google.android.gm" else "com.whatsapp"
        val packageReady = { access.snapshotActiveWindow().optString("package") == packageName }
        if (!packageReady()) {
            goal.completedSubgoals.clear()
            goal.filledFields.clear()
            val launch = JSONObjectBuilder.openApp(packageName)
            if (!action("open_app") { access.executeProposedAction(launch, false) })
                return FormResult.Blocked("Could not open the app.")
        }
        if (!awaitUi(12000, packageReady)) return FormResult.Blocked("The app is still loading. Try again when it opens.")

        if (isMail) {
            if ("open_compose" !in goal.completedSubgoals) {
                if (access.formField(FormField.RECIPIENT) != null) {
                    if (!goal.takeStep() || !access.navigate("back"))
                        return FormResult.Blocked("Return to the Gmail inbox first.")
                    if (!awaitUi(5000) { access.formField(FormField.RECIPIENT) == null })
                        return FormResult.Blocked("Return to the Gmail inbox first.")
                }
                if (!awaitUi(5000) { access.hasVisibleLabel(listOf("Compose", "Compose email", "compose_button")) } ||
                    !action("open_compose") { access.tapVisible(listOf("Compose", "Compose email", "compose_button")) })
                    return FormResult.Blocked("Open Compose in Gmail and try again.")
            }
            if (!awaitUi(8000) { access.formField(FormField.RECIPIENT) != null })
                return FormResult.Blocked("Gmail's compose screen did not appear.")
            if (!access.recipientCommitted(recipient)) {
                if (!fill("to", FormField.RECIPIENT, recipient))
                    return FormResult.Blocked("Could not verify the recipient field.")
                if (!goal.takeStep()) return FormResult.Blocked("Task limit reached.")
                val ready = awaitUi(3500) {
                    access.recipientCommitted(recipient) || access.hasContactSuggestion(recipient) ||
                        (recipient.contains("@") && access.fieldContains(FormField.RECIPIENT, recipient))
                }
                if (ready && !access.recipientCommitted(recipient)) access.commitRecipient(recipient)
                val committed = ready && awaitUi(2500) { access.recipientCommitted(recipient) }
                if (!committed) {
                    goal.filledFields.remove("to")
                    return need("to_email", prompt("mail_lookup"))
                }
            }
            if (!fill("subject", FormField.SUBJECT, slot("subject")))
                return FormResult.Blocked("Could not verify the subject.")
            if (!fill("body", FormField.BODY, slot("body")))
                return FormResult.Blocked("Could not verify the mail body.")
        } else {
            if (access.formField(FormField.MESSAGE) != null && !access.chatMatches(recipient)) {
                if (!goal.takeStep() || !access.navigate("back") ||
                    !awaitUi(5000) { access.formField(FormField.MESSAGE) == null })
                    return FormResult.Blocked("Return to the chat list first.")
            }
            if (access.formField(FormField.MESSAGE) == null) {
                if (access.formField(FormField.SEARCH) == null && !action("open_search") { access.tapVisible(listOf("Search", "Search chats", "search"), exact = false) })
                    return FormResult.Blocked("Open WhatsApp search and try again.")
                if (!fill("contact", FormField.SEARCH, recipient))
                    return FormResult.Blocked("Could not verify the search field.")
                val found = awaitUi(5000) { access.hasContactSuggestion(recipient) }
                if (!goal.takeStep()) return FormResult.Blocked("Task limit reached.")
                if (!found || !access.tapContact(recipient)) return need("contact_lookup", prompt("contact_lookup"))
                goal.completedSubgoals.add("open_chat")
            }
            if (!awaitUi(6000) { access.formField(FormField.MESSAGE) != null })
                return FormResult.Blocked("The chat did not open.")
            if (!fill("message", FormField.MESSAGE, slot("message").ifBlank { slot("body") }))
                return FormResult.Blocked("Could not verify the message.")
        }
        goal.completedSubgoals.add("verify_draft")
        return if (goal.needsConfirmation) FormResult.ConfirmSend else FormResult.Complete
    }
}

private object JSONObjectBuilder {
    fun openApp(packageName: String) = org.json.JSONObject()
        .put("action", "open_app").put("package_name", packageName)
}
