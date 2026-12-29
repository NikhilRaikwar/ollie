package ai.ollie.app

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class Turn(val intent: String, val reply: String, val app: String)
internal class Conversation(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var lastTurn: Long? = null
    fun expire() {
        val last = lastTurn ?: return
        if (clock() - last >= 60000) clear()
    }
    val chat = ChatMemory()
    fun clear() { turns.clear(); chat.clear(); lastTurn = null }
    val turns = ArrayDeque<Turn>()
    fun remember(intent: String, reply: String, app: String) {
        expire()
        lastTurn = clock()
        if (!PlannerScreen.safe(intent) || !PlannerScreen.safe(reply)) return
        if (turns.size >= 4) turns.removeFirst()
        turns.addLast(Turn(intent.take(240), reply.take(240), app.take(160)))
    }
    fun resolve(text: String, foreground: String): String {
        expire()
        val last = turns.lastOrNull()?.takeIf { it.app == foreground } ?: return text
        val phrase = text.trim().trimEnd('.', '!', '।').lowercase()
        if (foreground == "com.google.android.youtube") {
            if (phrase in setOf("play it", "play that", "isko chalao", "इसे चलाओ", "पहला चलाओ")) {
                val video = VoiceShortcuts.video(last.intent) ?: return text
                return "YouTube play " + video.query
            }
            if (Regex("^(?:play|search|चलाओ|खोजो) .+").matches(phrase) &&
                !Guard.blocked(text) && !Guard.confirm(text) && !Execution.moreThanLaunch(phrase.substringAfter(' '))) {
                return "YouTube $text"
            }
        }
        return text
    }

    fun json(): JSONArray {
        expire()
        return JSONArray(turns.map { JSONObject().put("intent", it.intent).put("reply", it.reply).put("app", it.app) })
    }
}

internal class GoalState(
    val rawGoal: String,
    val intent: String = "other",
    val targetApp: String? = null,
    val slots: MutableMap<String, String?> = mutableMapOf(),
    val subgoals: List<String> = emptyList(),
    val goalId: String = UUID.randomUUID().toString(),
    var startedAt: Long = System.currentTimeMillis(),
    val needsConfirmation: Boolean = false,
    var targetPackage: String? = null,
) {
    val completedSubgoals = linkedSetOf<String>()
    val filledFields = linkedMapOf<String, String>()
    val askedQuestions = linkedSetOf<String>()
    val recentScreens = ArrayDeque<String>()
    var stepCount = 0
    var recoveryCount = 0
    var awaitingAnswerFor: String? = null
    private var waitingSince: Long? = null

    fun canStep(now: Long = System.currentTimeMillis()) =
        stepCount < MAX_STEPS && now - startedAt < MAX_MILLIS

    fun takeStep(now: Long = System.currentTimeMillis()): Boolean {
        if (!canStep(now)) return false
        stepCount++
        return true
    }

    fun verified(field: String, value: String, visible: String): Boolean {
        if (!matchesValue(value, visible)) return false
        filledFields[field] = value
        return true
    }

    fun askOnce(field: String): Boolean {
        if (!askedQuestions.add(field)) return false
        awaitingAnswerFor = field
        waitingSince = System.currentTimeMillis()
        return true
    }

    fun answer(value: String): Boolean {
        val field = awaitingAnswerFor ?: return false
        if (value.isBlank()) return false
        val slot = when (field) { "to_email" -> "to"; "contact_lookup" -> "contact"; else -> field }
        val normalized = if (value.contains("@") || field == "to_email") EmailAddress.fromText(value) ?: return false else value
        slots[slot] = normalized.trim().replace(Regex("\\s+ko$", RegexOption.IGNORE_CASE), "").trim()
        waitingSince?.let { startedAt += System.currentTimeMillis() - it }
        waitingSince = null
        awaitingAnswerFor = null
        return true
    }

    fun rememberScreen(hash: String): Boolean {
        val repeated = recentScreens.lastOrNull() == hash
        if (recentScreens.size >= 4) recentScreens.removeFirst()
        recentScreens.addLast(hash)
        return repeated
    }

    fun toJson(): JSONObject = JSONObject()
        .put("goal_id", goalId).put("raw_goal", rawGoal).put("intent", intent)
        .put("target_app", targetApp ?: JSONObject.NULL).put("target_package", targetPackage ?: JSONObject.NULL)
        .put("slots", JSONObject(slots.mapValues { it.value ?: JSONObject.NULL }))
        .put("subgoals", JSONArray(subgoals)).put("completed_subgoals", JSONArray(completedSubgoals.toList()))
        .put("filled_fields", JSONObject(filledFields as Map<*, *>))
        .put("asked_questions", JSONArray(askedQuestions.toList()))
        .put("recent_screen_hashes", JSONArray(recentScreens.toList()))
        .put("step_count", stepCount).put("recovery_count", recoveryCount)
        .put("awaiting_answer_for", awaitingAnswerFor ?: JSONObject.NULL)

    companion object {
        const val MAX_STEPS = 18
        const val MAX_MILLIS = 60_000L

        fun matchesValue(expected: String, visible: String): Boolean {
            fun normalize(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()
            return expected.isNotBlank() && normalize(visible).contains(normalize(expected))
        }

        fun fromPlan(raw: String, plan: JSONObject): GoalState {
            val values = plan.optJSONObject("slots") ?: JSONObject()
            val slots = mutableMapOf<String, String?>()
            for (key in listOf("to", "cc", "subject", "body", "query", "message", "contact")) {
                slots[key] = if (values.isNull(key)) null else values.optString(key).trim().ifBlank { null }
            }
            val goals = plan.optJSONArray("subgoals") ?: JSONArray()
            return GoalState(raw, plan.optString("intent", "other"),
                if (plan.isNull("target_app")) null else plan.optString("target_app"), slots,
                (0 until goals.length()).map { goals.optString(it) },
                needsConfirmation = plan.optBoolean("needs_confirmation_before_irreversible_action"))
        }
    }
}
