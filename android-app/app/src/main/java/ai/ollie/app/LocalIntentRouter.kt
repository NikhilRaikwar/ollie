package ai.ollie.app

import org.json.JSONObject

internal object LocalIntentRouter {
    fun languageStyle(text: String, detected: String): Pair<String, String> {
        val mixed = Regex("""(?i)\b(bhai|yaar|khol|kholo|karo|mein|mujhe|ruk|aur|ko|lagao)\b""").containsMatchIn(text)
        val lang = if (mixed) "hi-IN" else detected.takeIf { it.matches(Regex("[a-z]{2}-IN")) } ?: "en-IN"
        return lang to when {
            mixed -> "casual_hinglish"
            lang == "hi-IN" -> "warm_hindi"
            lang == "en-IN" -> "english_indian"
            else -> "polite_regional"
        }
    }

    fun route(text: String): JSONObject? {
        val cleaned = text.trim().trimEnd('.', '!', '?')
        val lower = cleaned.lowercase()
        fun action(type: String, reply: String) = JSONObject().put("action", type).put("spoken_reply", reply)
            .put("is_terminal", true).put("requires_confirmation", false)
        if (lower in setOf("stop", "ruk", "ruko", "bas", "रुको", "बस")) return action("stop", "Stopped")
        if (lower in setOf("go back", "back", "peeche jao", "wapas jao", "पीछे जाओ")) return action("back", "Going back")
        if (lower in setOf("home", "home screen", "go home", "home jao")) return action("home", "Opening home")
        if (lower in setOf("scroll down", "neeche karo")) return action("scroll", "Scrolling down").put("direction", "down")
        if (lower in setOf("scroll up", "upar karo")) return action("scroll", "Scrolling up").put("direction", "up")
        if (cleaned.contains("@") || Regex("""(?i)\b(and|then|aur|phir|draft|compose|mail|message|send)\b|और|फिर""").containsMatchIn(cleaned)) return null
        val match = Regex("""(?i)^(?:please\s+)?(?:open|launch|start)\s+(.+)$|^(.+?)\s+(?:kholo|khol do|khol de|open karo|खोलो|खोल दो)$""").matchEntire(cleaned) ?: return null
        val app = match.groups[1]?.value ?: match.groups[2]?.value ?: return null
        return action("open_app", "Opening $app").put("target_text", app.trim())
    }
}
