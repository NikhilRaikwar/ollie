package ai.ollie.app

internal object GoalPhrases {
    private val regional = mapOf(
        "ta-IN" to listOf("மின்னஞ்சல் யாருக்கு?", "செய்தி யாருக்கு?", "அவர்களின் மின்னஞ்சல் முகவரி என்ன?", "WhatsApp பெயர் என்ன?", "வரைவு தயாராக உள்ளது."),
        "te-IN" to listOf("మెయిల్ ఎవరికి రాయాలి?", "మెసేజ్ ఎవరికి?", "వారి ఈమెయిల్ చిరునామా ఏమిటి?", "WhatsApp పేరు ఏమిటి?", "డ్రాఫ్ట్ సిద్ధంగా ఉంది."),
        "mr-IN" to listOf("मेल कोणाला लिहायचा आहे?", "मेसेज कोणाला लिहायचा आहे?", "त्यांचा ईमेल पत्ता काय आहे?", "WhatsApp वर त्यांचे नाव काय आहे?", "मसुदा तयार आहे."),
        "bn-IN" to listOf("কাকে মেইল লিখব?", "কাকে মেসেজ লিখব?", "তাঁর ইমেইল ঠিকানা কী?", "WhatsApp-এ নাম কী?", "খসড়া তৈরি হয়েছে।"),
        "gu-IN" to listOf("મેલ કોને લખવો છે?", "મેસેજ કોને લખવો છે?", "તેમનું ઈમેલ સરનામું શું છે?", "WhatsApp પર નામ શું છે?", "ડ્રાફ્ટ તૈયાર છે."),
        "kn-IN" to listOf("ಯಾರಿಗೆ ಮೇಲ್ ಬರೆಯಬೇಕು?", "ಯಾರಿಗೆ ಸಂದೇಶ ಬರೆಯಬೇಕು?", "ಅವರ ಇಮೇಲ್ ವಿಳಾಸ ಏನು?", "WhatsApp ಹೆಸರು ಏನು?", "ಡ್ರಾಫ್ಟ್ ಸಿದ್ಧವಾಗಿದೆ."),
        "ml-IN" to listOf("ആർക്കാണ് മെയിൽ എഴുതേണ്ടത്?", "ആർക്കാണ് സന്ദേശം എഴുതേണ്ടത്?", "അവരുടെ ഇമെയിൽ വിലാസം എന്താണ്?", "WhatsApp പേര് എന്താണ്?", "ഡ്രാഫ്റ്റ് തയ്യാറാണ്."),
        "pa-IN" to listOf("ਮੇਲ ਕਿਸ ਨੂੰ ਲਿਖਣੀ ਹੈ?", "ਸੁਨੇਹਾ ਕਿਸ ਨੂੰ ਲਿਖਣਾ ਹੈ?", "ਉਨ੍ਹਾਂ ਦਾ ਈਮੇਲ ਪਤਾ ਕੀ ਹੈ?", "WhatsApp ਉੱਤੇ ਨਾਮ ਕੀ ਹੈ?", "ਡਰਾਫਟ ਤਿਆਰ ਹੈ."),
    )

    fun text(kind: String, language: String, style: String): String {
        val index = when (kind) { "mail_to" -> 0; "message_to" -> 1; "mail_lookup" -> 2; "contact_lookup" -> 3; else -> 4 }
        regional[language]?.let { return it[index] }
        if (style == "casual_hinglish") return listOf(
            "Kisko mail draft karna hai?", "Kisko message likhna hai?", "Gmail mein unka email address kya hai?",
            "WhatsApp par contact ka exact naam kya hai?", "Draft taiyaar hai!"
        )[index]
        if (language == "hi-IN") return listOf(
            "मेल किसे लिखना है?", "मैसेज किसे लिखना है?", "उनका ईमेल पता क्या है?", "WhatsApp पर उनका सही नाम क्या है?", "ड्राफ्ट तैयार है।"
        )[index]
        return listOf("Who should the email be addressed to?", "Who is the message for?",
            "What is their email address?", "What is the contact's exact WhatsApp name?", "Your draft is ready.")[index]
    }

    fun completion(goal: String, language: String, style: String): String {
        if (UniversalCommands.isEmailDraft(goal)) return text("complete", language, style)
        val wifi = UniversalCommands.wifiDesired(goal)
        val bluetooth = UniversalCommands.bluetoothDesired(goal)
        val appName = Regex("(?i)\\b(?:youtube|settings|chrome|whatsapp|instagram|gmail|files|camera|calculator)\\b").find(goal)?.value
        val key = when {
            wifi != null -> if (wifi) "wifi_on" else "wifi_off"
            bluetooth != null -> if (bluetooth) "bluetooth_on" else "bluetooth_off"
            Regex("(?i)youtube.*(?:search|find)|(?:search|find).*youtube|यूट्यूब.*(?:खोज|ढूंढ)").containsMatchIn(goal) -> "youtube"
            Regex("(?i)aadhaar|aadhar|आधार|file|document|फ़ाइल|கோப்பு|ఫైల్").containsMatchIn(goal) -> "file_found"
            Regex("(?i)scan|explain|समझाओ|சொல்லு|వివరించు").containsMatchIn(goal) -> "explained"
            appName != null && Regex("(?i)\\b(?:open|launch|start|kholo|khol|खोलो|திற|తెరువు)\\b").containsMatchIn(goal) -> "app_opened"
            Regex("(?i)https?://|\\b[a-z0-9-]+\\.[a-z]{2,}\\b").containsMatchIn(goal) -> "website_opened"
            else -> "done"
        }
        if (language == "hi-IN" && style == "casual_hinglish") return when (key) {
            "wifi_on" -> "Wi-Fi chalu kar diya!"
            "wifi_off" -> "Wi-Fi band kar diya!"
            "bluetooth_on" -> "Bluetooth chalu kar diya!"
            "bluetooth_off" -> "Bluetooth band kar diya!"
            "file_found" -> "File mil gayi!"
            "explained" -> "Samjha diya!"
            "youtube" -> "YouTube par result khol diya!"
            "app_opened" -> "$appName khul gaya!"
            "website_opened" -> "Website khul gayi!"
            else -> "Ho gaya! Ab aap aage badh sakte ho."
        }
        if (key == "youtube") return when (language) {
            "hi-IN" -> "YouTube पर खोज पूरी हो गई।"
            "ta-IN" -> "YouTube தேடல் முடிந்தது."
            "te-IN" -> "YouTube శోధన పూర్తయింది."
            "mr-IN" -> "YouTube वर शोध पूर्ण झाला."
            "bn-IN" -> "YouTube-এ খোঁজা শেষ হয়েছে।"
            "gu-IN" -> "YouTube પર શોધ પૂરી થઈ."
            "kn-IN" -> "YouTube ಹುಡುಕಾಟ ಮುಗಿದಿದೆ."
            "ml-IN" -> "YouTube തിരച്ചിൽ പൂർത്തിയായി."
            "pa-IN" -> "YouTube ਦੀ ਖੋਜ ਪੂਰੀ ਹੋ ਗਈ।"
            "od-IN" -> "YouTube ରେ ଖୋଜିବା ସରିଲା।"
            else -> "The YouTube search is ready."
        }
        if (key == "app_opened" && language in setOf("hi-IN", "en-IN")) return if (language == "hi-IN") "$appName खुल गया।" else "$appName is open."
        if (key == "website_opened" && language in setOf("hi-IN", "en-IN")) return if (language == "hi-IN") "वेबसाइट खुल गई।" else "The website is open."
        val localized = mapOf(
            "hi-IN" to mapOf("wifi_on" to "Wi-Fi चालू कर दिया।", "wifi_off" to "Wi-Fi बंद कर दिया।", "bluetooth_on" to "Bluetooth चालू कर दिया।", "bluetooth_off" to "Bluetooth बंद कर दिया।", "file_found" to "फ़ाइल मिल गई।", "explained" to "मैंने समझा दिया।", "done" to "हो गया। अब आप आगे बढ़ सकते हैं।"),
            "ta-IN" to mapOf("wifi_on" to "Wi-Fi இயக்கப்பட்டது.", "wifi_off" to "Wi-Fi அணைக்கப்பட்டது.", "bluetooth_on" to "Bluetooth இயக்கப்பட்டது.", "bluetooth_off" to "Bluetooth அணைக்கப்பட்டது.", "file_found" to "கோப்பு கிடைத்தது.", "explained" to "விளக்கிவிட்டேன்.", "done" to "முடிந்தது. இப்போது தொடரலாம்."),
            "te-IN" to mapOf("wifi_on" to "Wi-Fi ఆన్ చేశాను.", "wifi_off" to "Wi-Fi ఆఫ్ చేశాను.", "bluetooth_on" to "Bluetooth ఆన్ చేశాను.", "bluetooth_off" to "Bluetooth ఆఫ్ చేశాను.", "file_found" to "ఫైల్ దొరికింది.", "explained" to "వివరించాను.", "done" to "పూర్తైంది. ఇప్పుడు కొనసాగండి."),
            "mr-IN" to mapOf("wifi_on" to "Wi-Fi सुरू केले.", "wifi_off" to "Wi-Fi बंद केले.", "bluetooth_on" to "Bluetooth सुरू केले.", "bluetooth_off" to "Bluetooth बंद केले.", "file_found" to "फाइल सापडली.", "explained" to "समजावून सांगितले.", "done" to "झाले. आता पुढे जा."),
            "bn-IN" to mapOf("wifi_on" to "Wi-Fi চালু করেছি।", "wifi_off" to "Wi-Fi বন্ধ করেছি।", "bluetooth_on" to "Bluetooth চালু করেছি।", "bluetooth_off" to "Bluetooth বন্ধ করেছি।", "file_found" to "ফাইলটি পেয়েছি।", "explained" to "বুঝিয়ে দিয়েছি।", "done" to "হয়ে গেছে। এবার এগিয়ে যান।"),
            "gu-IN" to mapOf("wifi_on" to "Wi-Fi ચાલુ કર્યું.", "wifi_off" to "Wi-Fi બંધ કર્યું.", "bluetooth_on" to "Bluetooth ચાલુ કર્યું.", "bluetooth_off" to "Bluetooth બંધ કર્યું.", "file_found" to "ફાઇલ મળી ગઈ.", "explained" to "સમજાવી દીધું.", "done" to "થઈ ગયું. હવે આગળ વધો."),
            "kn-IN" to mapOf("wifi_on" to "Wi-Fi ಆನ್ ಮಾಡಿದೆ.", "wifi_off" to "Wi-Fi ಆಫ್ ಮಾಡಿದೆ.", "bluetooth_on" to "Bluetooth ಆನ್ ಮಾಡಿದೆ.", "bluetooth_off" to "Bluetooth ಆಫ್ ಮಾಡಿದೆ.", "file_found" to "ಫೈಲ್ ಸಿಕ್ಕಿತು.", "explained" to "ವಿವರಿಸಿದ್ದೇನೆ.", "done" to "ಆಯಿತು. ಈಗ ಮುಂದುವರಿಯಿರಿ."),
            "ml-IN" to mapOf("wifi_on" to "Wi-Fi ഓൺ ചെയ്തു.", "wifi_off" to "Wi-Fi ഓഫ് ചെയ്തു.", "bluetooth_on" to "Bluetooth ഓൺ ചെയ്തു.", "bluetooth_off" to "Bluetooth ഓഫ് ചെയ്തു.", "file_found" to "ഫയൽ കണ്ടെത്തി.", "explained" to "വിശദീകരിച്ചു.", "done" to "കഴിഞ്ഞു. ഇനി തുടരാം."),
            "pa-IN" to mapOf("wifi_on" to "Wi-Fi ਚਾਲੂ ਕਰ ਦਿੱਤਾ।", "wifi_off" to "Wi-Fi ਬੰਦ ਕਰ ਦਿੱਤਾ।", "bluetooth_on" to "Bluetooth ਚਾਲੂ ਕਰ ਦਿੱਤਾ।", "bluetooth_off" to "Bluetooth ਬੰਦ ਕਰ ਦਿੱਤਾ।", "file_found" to "ਫ਼ਾਈਲ ਮਿਲ ਗਈ।", "explained" to "ਸਮਝਾ ਦਿੱਤਾ।", "done" to "ਹੋ ਗਿਆ। ਹੁਣ ਅੱਗੇ ਵਧੋ।"),
            "od-IN" to mapOf("wifi_on" to "Wi-Fi ଚାଲୁ କରିଦେଲି।", "wifi_off" to "Wi-Fi ବନ୍ଦ କରିଦେଲି।", "bluetooth_on" to "Bluetooth ଚାଲୁ କରିଦେଲି।", "bluetooth_off" to "Bluetooth ବନ୍ଦ କରିଦେଲି।", "file_found" to "ଫାଇଲ୍ ମିଳିଗଲା।", "explained" to "ବୁଝାଇଦେଲି।", "done" to "ହୋଇଗଲା। ଏବେ ଆଗକୁ ବଢ଼ନ୍ତୁ।"),
        )
        val responses = localized[language]
        return responses?.get(key) ?: responses?.get("done") ?: when (key) {
            "wifi_on" -> "Wi-Fi is on."
            "wifi_off" -> "Wi-Fi is off."
            "bluetooth_on" -> "Bluetooth is on."
            "bluetooth_off" -> "Bluetooth is off."
            "file_found" -> "I found the file."
            "explained" -> "I’ve explained it."
            else -> "Done. You can continue from here."
        }
    }

    fun guidance(action: String, target: String, language: String, style: String): String {
        val label = target.takeIf { it.isNotBlank() && it != "null" } ?: "highlighted control"
        if (language == "hi-IN" && style == "casual_hinglish") return when (action) {
            "type" -> "Blue ring wale field mein text type kijiye: $label."
            "scroll" -> "Blue ring wale area ko scroll kijiye."
            else -> "Blue ring par tap kijiye: $label."
        }
        val step = when (action) { "type" -> 1; "scroll" -> 2; else -> 0 }
        val templates = mapOf(
            "en-IN" to listOf("Tap the blue ring on $label.", "Type the requested text in the blue-ring field.", "Scroll the highlighted area to continue."),
            "hi-IN" to listOf("नीले घेरे वाले $label पर टैप करें।", "नीले घेरे वाले फ़ील्ड में माँगा गया टेक्स्ट लिखें।", "आगे बढ़ने के लिए हाइलाइट किए गए हिस्से को स्क्रॉल करें।"),
            "ta-IN" to listOf("நீல வட்டத்தில் உள்ள $label-ஐத் தட்டவும்.", "நீல வட்டமிட்ட புலத்தில் கேட்ட உரையைத் தட்டச்சு செய்யவும்.", "தொடர்ந்து செல்ல முன்னிலைப்படுத்திய பகுதியை உருட்டவும்."),
            "te-IN" to listOf("నీలి వలయం ఉన్న $label ను నొక్కండి.", "నీలి వలయం ఉన్న ఫీల్డ్‌లో అడిగిన వచనాన్ని టైప్ చేయండి.", "కొనసాగడానికి హైలైట్ చేసిన భాగాన్ని స్క్రోల్ చేయండి."),
            "mr-IN" to listOf("निळ्या वर्तुळातील $label वर टॅप करा.", "निळ्या वर्तुळातील फील्डमध्ये सांगितलेला मजकूर टाइप करा.", "पुढे जाण्यासाठी हायलाइट केलेला भाग स्क्रोल करा."),
            "bn-IN" to listOf("নীল বৃত্তের $label-এ ট্যাপ করুন।", "নীল বৃত্তের ঘরে বলা লেখাটি টাইপ করুন।", "এগোতে হাইলাইট করা অংশটি স্ক্রল করুন।"),
            "gu-IN" to listOf("વાદળી વર્તુળમાં આવેલા $label પર ટૅપ કરો.", "વાદળી વર્તુળવાળા ક્ષેત્રમાં માંગેલો લખાણ લખો.", "આગળ વધવા હાઇલાઇટ કરેલો ભાગ સ્ક્રોલ કરો."),
            "kn-IN" to listOf("ನೀಲಿ ವೃತ್ತದಲ್ಲಿರುವ $label ಅನ್ನು ಟ್ಯಾಪ್ ಮಾಡಿ.", "ನೀಲಿ ವೃತ್ತದ ಕ್ಷೇತ್ರದಲ್ಲಿ ಕೇಳಿದ ಪಠ್ಯವನ್ನು ಟೈಪ್ ಮಾಡಿ.", "ಮುಂದುವರಿಯಲು ಹೈಲೈಟ್ ಮಾಡಿದ ಭಾಗವನ್ನು ಸ್ಕ್ರಾಲ್ ಮಾಡಿ."),
            "ml-IN" to listOf("നീല വൃത്തത്തിലുള്ള $label ടാപ്പ് ചെയ്യുക.", "നീല വൃത്തമുള്ള ഫീൽഡിൽ ആവശ്യപ്പെട്ട വാചകം ടൈപ്പ് ചെയ്യുക.", "തുടരാൻ ഹൈലൈറ്റ് ചെയ്ത ഭാഗം സ്ക്രോൾ ചെയ്യുക."),
            "pa-IN" to listOf("ਨੀਲੇ ਘੇਰੇ ਵਾਲੇ $label ਉੱਤੇ ਟੈਪ ਕਰੋ।", "ਨੀਲੇ ਘੇਰੇ ਵਾਲੇ ਖਾਨੇ ਵਿੱਚ ਮੰਗਿਆ ਲਿਖੋ।", "ਅੱਗੇ ਜਾਣ ਲਈ ਹਾਈਲਾਈਟ ਕੀਤਾ ਹਿੱਸਾ ਸਕ੍ਰੋਲ ਕਰੋ।"),
            "od-IN" to listOf("ନୀଳ ବୃତ୍ତରେ ଥିବା $label ଉପରେ ଟ୍ୟାପ୍ କରନ୍ତୁ।", "ନୀଳ ବୃତ୍ତ ଥିବା ଘରେ ମାଗିଥିବା ଲେଖା ଟାଇପ୍ କରନ୍ତୁ।", "ଆଗକୁ ଯିବାକୁ ହାଇଲାଇଟ୍ ହୋଇଥିବା ଅଂଶକୁ ସ୍କ୍ରୋଲ୍ କରନ୍ତୁ।"),
        )
        return (templates[language] ?: templates.getValue("en-IN")).get(step)
    }
}
