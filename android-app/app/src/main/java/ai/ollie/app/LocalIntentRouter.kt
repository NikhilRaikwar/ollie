package ai.ollie.app

import org.json.JSONObject
import java.util.Locale

internal object LocalIntentRouter {
    private val supported = setOf("bn-IN", "en-IN", "gu-IN", "hi-IN", "kn-IN", "ml-IN", "mr-IN", "od-IN", "pa-IN", "ta-IN", "te-IN")

    fun languageStyle(text: String, detected: String): Pair<String, String> {
        val value = UniversalCommands.normalizeNoisy(text)
        val script = when {
            Regex("[\\u0B80-\\u0BFF]").containsMatchIn(value) -> "ta-IN"
            Regex("[\\u0C00-\\u0C7F]").containsMatchIn(value) -> "te-IN"
            Regex("[\\u0980-\\u09FF]").containsMatchIn(value) -> "bn-IN"
            Regex("[\\u0A80-\\u0AFF]").containsMatchIn(value) -> "gu-IN"
            Regex("[\\u0C80-\\u0CFF]").containsMatchIn(value) -> "kn-IN"
            Regex("[\\u0D00-\\u0D7F]").containsMatchIn(value) -> "ml-IN"
            Regex("[\\u0A00-\\u0A7F]").containsMatchIn(value) -> "pa-IN"
            Regex("[\\u0B00-\\u0B7F]").containsMatchIn(value) -> "od-IN"
            Regex("[\\u0900-\\u097F]").containsMatchIn(value) -> if (Regex("शोधा|दाखवा|माझा|मला|उघडा").containsMatchIn(value)) "mr-IN" else detected.takeIf { it in setOf("hi-IN", "mr-IN") } ?: "hi-IN"
            else -> null
        }
        val hindiCue = Regex("(?i)\\b(?:bhai|yaar|mujhe|karo|kar|krdo|kholo|khol|band|bnd|chalu|dikhao|kaise|batao|mein|pe|par|dhundho)\\b").containsMatchIn(value)
        val romanRegional = when {
            Regex("(?i)\\b(?:enna|eppadi|enga|thedu|kaami|sollu|pannu|thir|venum)\\b").containsMatchIn(value) -> "ta-IN"
            Regex("(?i)\\b(?:nenu|ekkada|ela|cheppu|chupinchu|veduku|teruvu|pettu|kavali)\\b").containsMatchIn(value) -> "te-IN"
            Regex("(?i)\\b(?:kuthe|sanga|dakhva|shodha|majha|mala|karaycha)\\b").containsMatchIn(value) -> "mr-IN"
            Regex("(?i)\\b(?:kothay|dekhao|khuj|korbo)\\b").containsMatchIn(value) -> "bn-IN"
            Regex("(?i)\\b(?:batavo|shodho|karvu|mane)\\b").containsMatchIn(value) -> "gu-IN"
            Regex("(?i)\\b(?:hege|elli|torisu|heli|huduku|maadi)\\b").containsMatchIn(value) -> "kn-IN"
            Regex("(?i)\\b(?:evide|engane|parayu|kaanikk|thirayu|venam)\\b").containsMatchIn(value) -> "ml-IN"
            Regex("(?i)\\b(?:kithe|dasso|labho)\\b").containsMatchIn(value) -> "pa-IN"
            Regex("(?i)\\b(?:kouthi|kemiti|kahiba|dekha|khoja)\\b").containsMatchIn(value) -> "od-IN"
            else -> null
        }
        val code = script ?: romanRegional ?: if (hindiCue && detected in setOf("en-IN", "unknown")) "hi-IN"
            else detected.takeIf { it in supported } ?: if (hindiCue) "hi-IN" else "en-IN"
        val mixed = code == "hi-IN" && hindiCue && !Regex("[\\u0900-\\u097F]").containsMatchIn(value)
        return code to when {
            mixed -> "casual_hinglish"
            code == "hi-IN" -> "warm_hindi"
            code == "en-IN" -> "english_indian"
            else -> "polite_regional"
        }
    }

    fun appName(app: String): String = when (app.trim().lowercase(Locale.ROOT)) {
            "brave browser", "brave", "ब्रेव ब्राउज़र", "ब्रेव ब्राउजर", "ब्रेव" -> "Brave"
            "yt", "you tube", "यूट्यूब", "यू ट्यूब" -> "YouTube"
            "whats app", "व्हाट्सएप", "व्हाट्सऐप" -> "WhatsApp"
            else -> TurnLanguage.app(app.trim()) ?: app.trim()
        }

    fun route(text: String): JSONObject? {
        val cleaned = UniversalCommands.normalizeNoisy(text).trim().trimEnd('.', '!', '?')
        val lower = cleaned.lowercase(Locale.ROOT)
        fun action(type: String, reply: String) = JSONObject().put("action", type).put("spoken_reply", reply)
            .put("is_terminal", true).put("requires_confirmation", false)
        TurnLanguage.regionalLaunch(cleaned)?.let { return action("open_app", "Opening $it").put("target_text", it) }
        if (lower in setOf("stop", "ruk", "ruko", "bas", "रुको", "बस", "நிறுத்து", "ఆపు", "ನಿಲ್ಲಿಸು")) return action("stop", "Stopped")
        if (lower in setOf("go back", "back", "peeche jao", "wapas jao", "पीछे जाओ", "திரும்பு", "వెనక్కి వెళ్లు")) return action("back", "Going back")
        if (lower in setOf("home", "home screen", "go home", "home jao", "होम जाओ")) return action("home", "Opening home")
        if (lower in setOf("scroll down", "neeche karo", "नीचे करो")) return action("scroll", "Scrolling down").put("direction", "down")
        if (lower in setOf("scroll up", "upar karo", "ऊपर करो")) return action("scroll", "Scrolling up").put("direction", "up")
        if (UniversalCommands.wifiDesired(cleaned) != null || UniversalCommands.bluetoothDesired(cleaned) != null) return null
        if (Regex("(?i)\\b(?:wifi|wi-fi|bluetooth|settings?|setting)\\b|वाई-?फाई|ब्लूटूथ|सेटिंग|வைஃபை|விவைபை|வழங்க|వైఫై|బ్లూటూత్|సెట్టింగ్స్").containsMatchIn(cleaned)) return null
        if (cleaned.contains("@") || Regex("(?i)\\b(and|then|aur|phir|jaakar|jaake|search|find|play|type|draft|compose|mail|message|send)\\b|और|फिर|ढूंढ|चलाओ").containsMatchIn(cleaned)) return null
        if (CallIntentRouter.channel(cleaned) != null || Regex("(?i)भेज|मैसेज|मेसेज|सर्च|बजाओ|लगाओ").containsMatchIn(cleaned)) return null
        val match = Regex("(?i)^(?:please\\s+)?(?:open|launch|start|kholo|khol do|khol de|खोलो|खोल दो)\\s+(.+)$|^(.+?)\\s+(?:kholo|khol do|khol de|open karo|खोलो|खोल दो)$").matchEntire(cleaned) ?: return null
        val app = match.groups[1]?.value ?: match.groups[2]?.value ?: return null
        val target = appName(app)
        return action("open_app", "Opening $target").put("target_text", target)
    }
}
