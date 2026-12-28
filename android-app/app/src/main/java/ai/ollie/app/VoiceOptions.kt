package ai.ollie.app

internal object VoiceOptions {
    val languages = linkedMapOf(
        "auto" to "Auto-detect", "hi-IN" to "हिन्दी", "en-IN" to "English",
        "ta-IN" to "தமிழ்", "te-IN" to "తెలుగు", "mr-IN" to "मराठी",
        "bn-IN" to "বাংলা", "gu-IN" to "ગુજરાતી", "kn-IN" to "ಕನ್ನಡ",
        "ml-IN" to "മലയാളം", "pa-IN" to "ਪੰਜਾਬੀ", "od-IN" to "ଓଡ଼ିଆ"
    )

    fun reply(code: String?, spoken: Pair<String, String>): Pair<String, String> {
        if (code == null || code == "auto" || code !in languages) return spoken
        return code to when (code) {
            "hi-IN" -> "warm_hindi"
            "en-IN" -> "english_indian"
            else -> "polite_regional"
        }
    }
}
