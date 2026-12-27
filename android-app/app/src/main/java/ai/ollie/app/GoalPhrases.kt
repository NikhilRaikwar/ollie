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
}
