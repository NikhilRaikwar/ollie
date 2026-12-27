package ai.ollie.app

import org.json.JSONObject
import java.util.Locale

internal object LocalIntentRouter {
    private val apps = listOf("Gmail", "WhatsApp", "YouTube", "Settings", "Chrome", "Instagram", "Camera", "Calculator", "Files", "Photos", "Phone", "Messages")
    private val launchWords = Regex("^(?:please\\s+)?(?:open|launch|start)\\s+(.+)$|^(.+?)\\s+(?:kholo|khol do|khol de|open karo|खोलो|खोल दो|திற)[.!?]*$", RegexOption.IGNORE_CASE)
    fun languageStyle(text: String, detected: String): Pair<String, String> {
        val mixed = Regex("\\b(bhai|yaar|khol|kholo|karo|mein|mujhe|ruk|aur|ko|lagao)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val lang = if (mixed) "hi-IN" else detected.takeIf { it.matches(Regex("[a-z]{2}-IN")) } ?: "en-IN"
        return lang to when {
            mixed -> "casual_hinglish"
            lang == "hi-IN" -> "warm_hindi"
            lang == "en-IN" -> "english_indian"
            else -> "polite_regional"
        }
    }
    fun route(text: String): JSONObject? {
        val cleaned = text.trim().trimEnd('.', '!', '?').lowercase(Locale.ROOT)
        if (cleaned in setOf("stop", "ruk", "ruko", "bas", "रुको", "बस")) return action("stop", "Stopped")
        if (cleaned in setOf("go back", "back", "peeche jao", "wapas jao", "पीछे जाओ")) return action("back", "Going back")
        if (cleaned in setOf("home", "home screen", "go home", "home jao")) return action("home", "Opening home")
        if (cleaned in setOf("scroll down", "neeche karo")) return action("scroll", "Scrolling down").put("direction", "down")
        if (cleaned in setOf("scroll up", "upar karo")) return action("scroll", "Scrolling up").put("direction", "up")
        val match = launchWords.matchEntire(cleaned) ?: return null
        val name = (match.groups[1]?.value ?: match.groups[2]?.value ?: return null).trim()
        val app = apps.firstOrNull { it.lowercase(Locale.ROOT) == name } ?: return null
        return action("open_app", "Opening $app").put("target_text", app).put("is_terminal", true)
    }

    private fun action(type: String, reply: String) = JSONObject()
        .put("action", type).put("spoken_reply", reply).put("is_terminal", true)
        .put("requires_confirmation", false)
}
