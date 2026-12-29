package ai.ollie.app

internal object TurnTiming {
    fun expired(follow: Boolean, elapsed: Long) = elapsed >= (if (follow) 8000L else 10000L)
    const val silence = 1450
    fun waitFor(text: String, quiet: Int): Long {
        if (FollowUp().stop(text)) return 0
        val clean = text.trim().trimEnd('.', '!', '?', '।')
        val simple = clean.lowercase() in setOf("back", "home", "go back", "next", "done", "ho gaya") ||
            VoiceShortcuts.video(clean) != null || DraftEdit.parse(clean)?.rewrite != null
        return ((if (simple) 780 else silence) - quiet).coerceAtLeast(60).toLong()
    }
}

internal class FollowUp {
    private var opens = -1L
    fun finished(now: Long) { opens = now + 400 }
    fun clear() { opens = -1 }
    fun listening(now: Long, safe: Boolean) = safe && opens >= 0 && now in opens until opens + 8000
    fun stop(text: String) = text.trim().trimEnd('.', '!', '?', '।').lowercase() in setOf(
        "stop", "bas", "band karo", "cancel", "that's all", "that’s all", "bas karo", "ruk", "ruko",
        "बस", "बंद करो", "रुको", "நிறுத்து", "ఆపు", "ನಿಲ್ಲಿಸು", "থামো", "थांब", "બંધ કરો", "നിർത്തൂ", "ਰੁਕੋ", "ବନ୍ଦ କର")
}

internal object Guard {
    private val forbidden = Regex("""(?i)\b(pay(?:ment|ments)?|upi|checkout|transfer|delete|remove|erase|trash|buy|purchase|otp|pin|password|bhugtaan|mitao|hatao)\b|भुगतान|पेमेंट|मिटा|हटाओ|डिलीट|पैसे|செலுத்து|நீக்கு|చెల్లించ|తొలగ|পেমেন্ট|মুছ|ಪಾವತಿ|ಅಳಿಸು|ચુકવણી|કાઢી|പണം|നീക്കം|ਭੁਗਤਾਨ|ਮਿਟਾਓ|ପେମେଣ୍ଟ|ହଟା""")
    private val sensitive = Regex("""(?i)\b(send|post|publish|call|dial|submit|bhejo|verify)\b|भेज|कॉल|जमा|அனுப்பு|పంపు|ಕಳುಹಿಸು|পাঠাও|મોકલો|ਭੇਜ|അയക്ക|ପଠା""")
    fun blocked(value: String) = forbidden.containsMatchIn(value.replace('_', ' '))
    fun confirm(value: String) = sensitive.containsMatchIn(value.replace('_', ' '))
}
