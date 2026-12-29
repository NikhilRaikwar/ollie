package ai.ollie.app

import java.util.Locale

internal object TaskProgress {
    fun complete(answer: Boolean, verified: Boolean, goalMet: Boolean) = answer || (verified && goalMet)

    fun actionKey(action: String, target: String, input: String): String =
        listOf(action, target, input).joinToString("|") {
            it.takeUnless { value -> value == "null" }.orEmpty().trim().lowercase(Locale.ROOT)
        }

    fun shouldSpeak(reply: String, previous: String): Boolean =
        reply.trim().isNotEmpty() && reply.trim() != previous.trim()
}
