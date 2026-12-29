package ai.ollie.app

/** Short, language-matched prompt used when a named chat is already visible. */
internal object ChatPrompt {
    fun exactMessage(language: String, style: String): String {
        if (style == "casual_hinglish") {
            return "Sahi chat khuli hai. Jo message draft karwana hai, exact words bol do. Main Send nahi dabaaunga."
        }
        return when (language) {
            "hi-IN" -> "सही चैट खुली है। जो संदेश लिखना है, उसके ठीक शब्द बोलें। मैं Send नहीं दबाऊँगा।"
            "mr-IN" -> "योग्य चॅट उघडी आहे. लिहायचा संदेश नेमका सांगा. मी Send दाबणार नाही."
            "ta-IN" -> "சரியான அரட்டை திறந்துள்ளது. எழுத வேண்டிய செய்தியை அப்படியே சொல்லுங்கள். நான் Send-ஐ அழுத்தமாட்டேன்."
            "te-IN" -> "సరైన చాట్ తెరిచి ఉంది. రాయాల్సిన సందేశాన్ని అలాగే చెప్పండి. నేను Send నొక్కను."
            "bn-IN" -> "সঠিক চ্যাট খোলা আছে। যে বার্তাটি লিখতে চান, সেটি হুবহু বলুন। আমি Send চাপব না।"
            "gu-IN" -> "સાચી ચેટ ખુલ્લી છે. જે સંદેશ લખાવવો છે તે બરાબર બોલો. હું Send દબાવીશ નહીં."
            "kn-IN" -> "ಸರಿಯಾದ ಚಾಟ್ ತೆರೆದಿದೆ. ಬರೆಯಬೇಕಾದ ಸಂದೇಶವನ್ನು ಹಾಗೆಯೇ ಹೇಳಿ. ನಾನು Send ಒತ್ತುವುದಿಲ್ಲ."
            "ml-IN" -> "ശരിയായ ചാറ്റ് തുറന്നിട്ടുണ്ട്. എഴുതേണ്ട സന്ദേശം അതേപടി പറയൂ. ഞാൻ Send അമർത്തില്ല."
            "pa-IN" -> "ਸਹੀ ਚੈਟ ਖੁੱਲ੍ਹੀ ਹੈ। ਜੋ ਸੁਨੇਹਾ ਲਿਖਵਾਉਣਾ ਹੈ, ਉਹੀ ਬੋਲੋ। ਮੈਂ Send ਨਹੀਂ ਦਬਾਵਾਂਗਾ।"
            "od-IN", "or-IN" -> "ଠିକ୍ ଚାଟ୍ ଖୋଲା ଅଛି। ଯେଉଁ ବାର୍ତ୍ତା ଲେଖିବାକୁ ଚାହାନ୍ତି, ସେହି କଥା କୁହନ୍ତୁ। ମୁଁ Send ଦବାଇବି ନାହିଁ।"
            else -> "The matching chat is open. Say the exact message to draft; I will leave Send to you."
        }
    }
}
