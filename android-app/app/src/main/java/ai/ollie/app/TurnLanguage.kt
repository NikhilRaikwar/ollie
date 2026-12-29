package ai.ollie.app

internal data class TurnLanguage(
    val retry: String, val choose: String, val call: String, val draft: String,
    val approve: String, val cancel: String, val again: String, val next: String,
    val whatsapp: String, val youtube: String, val files: String, val open: String,
) {
    companion object {
        private val english = TurnLanguage("Check the screen and try again.", "Choose an app to continue.",
            "Check the number and confirm the call.", "Review the draft and tap Send yourself.",
            "Confirm", "Cancel", "retry", "next", "WhatsApp", "YouTube", "Files", "open")
        val languages = mapOf(
            "hi-IN" to TurnLanguage("स्क्रीन जाँचकर फिर बोलें।", "ऐप चुनें, मैं आगे बढ़ूँगा।", "नंबर देखकर कॉल की पुष्टि करें।", "ड्राफ्ट जाँचकर खुद भेजें।", "पुष्टि करें", "रद्द करें", "फिर से", "अगला", "व्हाट्सऐप", "यूट्यूब", "फ़ाइलें", "खोलें"),
            "mr-IN" to TurnLanguage("स्क्रीन तपासून पुन्हा सांगा.", "ॲप निवडा, मी पुढे जाईन.", "क्रमांक तपासून कॉलची पुष्टी करा.", "मसुदा तपासून स्वतः पाठवा.", "पुष्टी करा", "रद्द करा", "पुन्हा", "पुढे", "व्हॉट्सॲप", "युट्यूब", "फाइल्स", "उघडा"),
            "kn-IN" to TurnLanguage("ಪರದೆ ಪರಿಶೀಲಿಸಿ ಮತ್ತೆ ಹೇಳಿ.", "ಆ್ಯಪ್ ಆಯ್ಕೆ ಮಾಡಿ, ನಾನು ಮುಂದುವರಿಸುತ್ತೇನೆ.", "ಸಂಖ್ಯೆ ಪರಿಶೀಲಿಸಿ ಕರೆ ದೃಢಪಡಿಸಿ.", "ಕರಡು ಪರಿಶೀಲಿಸಿ ನೀವೇ ಕಳುಹಿಸಿ.", "ದೃಢಪಡಿಸಿ", "ರದ್ದು", "ಮತ್ತೆ", "ಮುಂದೆ", "ವಾಟ್ಸಾಪ್", "ಯೂಟ್ಯೂಬ್", "ಫೈಲ್‌ಗಳು", "ತೆರೆಯಿರಿ"),
            "ml-IN" to TurnLanguage("സ്ക്രീൻ പരിശോധിച്ച് വീണ്ടും പറയൂ.", "ആപ്പ് തിരഞ്ഞെടുക്കൂ, ഞാൻ തുടരാം.", "നമ്പർ പരിശോധിച്ച് കോൾ സ്ഥിരീകരിക്കൂ.", "കരട് പരിശോധിച്ച് സ്വയം അയയ്ക്കൂ.", "സ്ഥിരീകരിക്കുക", "റദ്ദാക്കുക", "വീണ്ടും", "അടുത്തത്", "വാട്സ്ആപ്പ്", "യൂട്യൂബ്", "ഫയലുകൾ", "തുറക്കൂ"),
            "ta-IN" to TurnLanguage("திரையைச் சரிபார்த்து மீண்டும் சொல்லுங்கள்.", "செயலியைத் தேர்ந்தெடுங்கள், நான் தொடர்கிறேன்.", "எண்ணைச் சரிபார்த்து அழைப்பை உறுதிப்படுத்துங்கள்.", "வரைவைச் சரிபார்த்து நீங்களே அனுப்புங்கள்.", "உறுதிப்படுத்து", "ரத்து", "மீண்டும்", "அடுத்து", "வாட்ஸ்அப்", "யூடியூப்", "கோப்புகள்", "திற"),
            "te-IN" to TurnLanguage("స్క్రీన్ చూసి మళ్లీ చెప్పండి.", "యాప్ ఎంచుకోండి, నేను కొనసాగిస్తాను.", "నంబర్ చూసి కాల్ నిర్ధారించండి.", "డ్రాఫ్ట్ చూసి మీరే పంపండి.", "నిర్ధారించండి", "రద్దు", "మళ్లీ", "తదుపరి", "వాట్సాప్", "యూట్యూబ్", "ఫైళ్లు", "తెరవండి"),
            "bn-IN" to TurnLanguage("স্ক্রিন দেখে আবার বলুন।", "অ্যাপ বেছে নিন, আমি এগোব।", "নম্বর দেখে কল নিশ্চিত করুন।", "খসড়া দেখে নিজে পাঠান।", "নিশ্চিত করুন", "বাতিল", "আবার", "পরবর্তী", "হোয়াটসঅ্যাপ", "ইউটিউব", "ফাইল", "খুলুন"),
            "gu-IN" to TurnLanguage("સ્ક્રીન તપાસીને ફરી કહો.", "ઍપ પસંદ કરો, હું આગળ વધીશ.", "નંબર તપાસી કૉલની પુષ્ટિ કરો.", "ડ્રાફ્ટ તપાસીને જાતે મોકલો.", "પુષ્ટિ કરો", "રદ કરો", "ફરી", "આગળ", "વોટ્સએપ", "યુટ્યુબ", "ફાઇલો", "ખોલો"),
            "pa-IN" to TurnLanguage("ਸਕ੍ਰੀਨ ਦੇਖ ਕੇ ਫਿਰ ਦੱਸੋ।", "ਐਪ ਚੁਣੋ, ਮੈਂ ਅੱਗੇ ਵਧਾਂਗਾ।", "ਨੰਬਰ ਦੇਖ ਕੇ ਕਾਲ ਦੀ ਪੁਸ਼ਟੀ ਕਰੋ।", "ਖਰੜਾ ਦੇਖ ਕੇ ਆਪ ਭੇਜੋ।", "ਪੁਸ਼ਟੀ ਕਰੋ", "ਰੱਦ ਕਰੋ", "ਦੁਬਾਰਾ", "ਅੱਗੇ", "ਵਟਸਐਪ", "ਯੂਟਿਊਬ", "ਫਾਈਲਾਂ", "ਖੋਲ੍ਹੋ"),
            "od-IN" to TurnLanguage("ସ୍କ୍ରିନ୍ ଦେଖି ପୁଣି କୁହନ୍ତୁ।", "ଆପ୍ ବାଛନ୍ତୁ, ମୁଁ ଆଗକୁ ବଢ଼ିବି।", "ନମ୍ବର ଦେଖି କଲ୍ ନିଶ୍ଚିତ କରନ୍ତୁ।", "ଚିଠା ଦେଖି ନିଜେ ପଠାନ୍ତୁ।", "ନିଶ୍ଚିତ କରନ୍ତୁ", "ବାତିଲ", "ପୁଣି", "ପରବର୍ତ୍ତୀ", "ହ୍ୱାଟ୍ସଆପ୍", "ୟୁଟ୍ୟୁବ୍", "ଫାଇଲ", "ଖୋଲନ୍ତୁ"),
        )
        fun forCode(code: String) = languages[code] ?: english
        fun app(value: String): String? {
            for (words in languages.values) when (value) {
                words.whatsapp -> return "WhatsApp"
                words.youtube -> return "YouTube"
                words.files -> return "Files"
            }
            return null
        }

        fun regionalLaunch(text: String): String? {
            val verb = languages.values.firstOrNull { text.endsWith(" " + it.open) }?.open ?: return null
            val name = text.removeSuffix(verb).trim()
            return app(name) ?: name.takeIf { it in setOf("WhatsApp", "YouTube", "Files") }
        }
    }
}
