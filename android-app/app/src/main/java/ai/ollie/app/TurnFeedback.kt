package ai.ollie.app

/** Localized recovery without sending private contact or field contents for translation. */
internal object TurnFeedback {
    private data class Words(val chat: String, val field: String, val connection: String, val verify: String)
    private val words = mapOf(
        "mr-IN" to Words("चॅट उघडली.", "आधी योग्य चॅटमधील मजकूर पेटी निवडा.", "नेटवर्क तपासून पुन्हा बोला.", "बदल दिसत नाही. योग्य स्क्रीन तपासा."),
        "ta-IN" to Words("உரையாடல் திறந்தது.", "சரியான உரையாடலின் உரைப் பெட்டியைத் தொடவும்.", "இணைப்பைச் சரிபார்த்து மீண்டும் சொல்லுங்கள்.", "மாற்றம் தெரியவில்லை. சரியான திரையைச் சரிபார்க்கவும்."),
        "te-IN" to Words("చాట్ తెరిచాను.", "సరైన చాట్‌లో టెక్స్ట్ బాక్స్‌ను నొక్కండి.", "కనెక్షన్ చూసి మళ్లీ చెప్పండి.", "మార్పు కనిపించలేదు. సరైన స్క్రీన్ చూడండి."),
        "bn-IN" to Words("চ্যাট খুলেছে।", "সঠিক চ্যাটের লেখার ঘরে চাপ দিন।", "ইন্টারনেট দেখে আবার বলুন।", "পরিবর্তন দেখা যাচ্ছে না। সঠিক স্ক্রিন দেখুন।"),
        "gu-IN" to Words("ચેટ ખૂલી ગઈ.", "સાચી ચેટમાં લખવાની જગ્યા પસંદ કરો.", "ઇન્ટરનેટ તપાસીને ફરી કહો.", "ફેરફાર દેખાતો નથી. યોગ્ય સ્ક્રીન તપાસો."),
        "kn-IN" to Words("ಚಾಟ್ ತೆರೆದಿದೆ.", "ಸರಿಯಾದ ಚಾಟ್‌ನ ಪಠ್ಯ ಪೆಟ್ಟಿಗೆಯನ್ನು ಒತ್ತಿ.", "ಸಂಪರ್ಕ ಪರಿಶೀಲಿಸಿ ಮತ್ತೆ ಹೇಳಿ.", "ಬದಲಾವಣೆ ಕಾಣುತ್ತಿಲ್ಲ. ಸರಿಯಾದ ಪರದೆಯನ್ನು ಪರಿಶೀಲಿಸಿ."),
        "ml-IN" to Words("ചാറ്റ് തുറന്നു.", "ശരിയായ ചാറ്റിലെ ടെക്സ്റ്റ് ബോക്സിൽ തൊടൂ.", "ഇന്റർനെറ്റ് പരിശോധിച്ച് വീണ്ടും പറയൂ.", "മാറ്റം കാണുന്നില്ല. ശരിയായ സ്ക്രീൻ പരിശോധിക്കൂ."),
        "pa-IN" to Words("ਚੈਟ ਖੁੱਲ੍ਹ ਗਈ।", "ਸਹੀ ਚੈਟ ਵਿੱਚ ਲਿਖਣ ਵਾਲੀ ਥਾਂ ਦਬਾਓ।", "ਇੰਟਰਨੈੱਟ ਵੇਖ ਕੇ ਦੁਬਾਰਾ ਬੋਲੋ।", "ਬਦਲਾਅ ਨਹੀਂ ਦਿਸਿਆ। ਸਹੀ ਸਕ੍ਰੀਨ ਵੇਖੋ।"),
        "od-IN" to Words("ଚାଟ୍ ଖୋଲିଲା।", "ଠିକ୍ ଚାଟ୍‌ରେ ଲେଖିବା ସ୍ଥାନ ଛୁଅନ୍ତୁ।", "ଇଣ୍ଟରନେଟ୍ ଯାଞ୍ଚ କରି ପୁଣି କୁହନ୍ତୁ।", "ପରିବର୍ତ୍ତନ ଦେଖାଗଲା ନାହିଁ। ଠିକ୍ ସ୍କ୍ରିନ୍ ଯାଞ୍ଚ କରନ୍ତୁ।")
    )
    fun opened(code: String) = words[code]?.chat ?: if (code == "hi-IN") "चैट खुल गई।" else "Chat opened."
    fun recover(code: String, reason: String): String {
        val local = words[code] ?: return TurnLanguage.forCode(code).retry
        return when {
            Regex("(?i)connection|network|server").containsMatchIn(reason) -> local.connection
            Regex("(?i)chat|draft|field|text box").containsMatchIn(reason) -> local.field
            Regex("(?i)check|verify|result|control|screen").containsMatchIn(reason) -> local.verify
            else -> TurnLanguage.forCode(code).retry
        }
    }
}
