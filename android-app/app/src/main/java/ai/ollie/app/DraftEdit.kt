package ai.ollie.app

/** Explicit requests concerning only the current field, never instructions to launch or submit. */
internal data class DraftEdit(val literal: String? = null, val rewrite: String? = null) {
    fun shouldApplyLocally(showMe: Boolean, currentChatComposer: Boolean): Boolean =
        !showMe || (rewrite != null && currentChatComposer)

    companion object {
        private val replyHere = Regex("""(?i)^(?:(?:please|yahan|yaha|here|इसमें|यहाँ|इसे|इसको|उसे|isko|ise|usse|use|isi chat mein|is chat me|in this chat)\s+)*(?:reply|respond|message|msg|मैसेज|जवाब|रिप्लाई|संदेश)(?:\s+(?:to this|to him|to her|karo|kar do|kar de|kr|krdo|likh do|likho|do|de|करो|कर दो|दे|दो|लिखो|लिख दो))?(?:[,:]?\s+(?:ki|कि|that|saying|with)\s+(.+)|[:,]\s*(.+))?$""")
        fun replyHere(raw: String): String? {
            val match = replyHere.matchEntire(raw.trim().trimEnd('.', '!', '।')) ?: return null
            return match.groupValues.drop(1).firstOrNull { it.isNotBlank() }.orEmpty()
        }
        private val dictate = Regex("""(?is)^(?:please\s+)?(?:(?:yahan|yaha|here|यहाँ|यहां|isme|इसमें)\s+)?(?:type|write|likh(?:o)?|लिखो?|टाइप|लिहा|எழுது|రాయండి|লিখুন|લખો|ಬರೆಯಿರಿ|എഴുതൂ|ਲਿਖੋ|ଲେଖ)(?:\s+(?:de|do|karo|kar do|kar de|kr do|kr de|कर दो|कर दे|करो|दे|दो))?(?:\s+(?:ki|कि))?[\s,:]+(.+)$""")
        private val chatDictate = Regex("""(?is)^(?:a\s+)?(?:message|msg|text|मैसेज|संदेश)\s+(?:likh\s+(?:do|de)|likh(?:o|na)?|लिख\s+(?:दो|दे)|लिख(?:ो|ना)?|write|type|எழுது|రాయండి|লিখুন|લખો|ಬರೆಯಿರಿ|എഴുതൂ|ਲਿਖੋ|ଲੇખ)(?:\s+(?:ki|कि|that|saying))?[\s,:]+(.+)$""")
        private val messageLead = Regex("""(?i)^(?:an?\s+)?(?:message|msg|text)\s+(?:to|for)\s+""")
        private val emptyMessageRequest = Regex("""(?is)^(?:(?:please\s+)?(?:write|draft|compose|type)\s+(?:a\s+)?(?:message|msg|text)|(?:message|msg|text|मैसेज|संदेश)\s+(?:likh|likhna|likhne|लिख|लिखना|लिखने)(?:\s+(?:do|de|hai|है|bola|बोला|दो|दे))?)$""")
        private val change = Regex("""(?i)^(?:(?:please|make|it|this|this message|translate|to|into|isko|ise|thoda|इसे|इसको|थोड़ा|और|more|in)\s+)*(english|अंग्रेज़ी|अंग्रेजी|इंग्लिश|professional|प्रोफेशनल|प्रोफ़ेशनल|short(?:er|en)?|छोटा|शॉर्ट)(?:\s+(?:me|mein|kar|kr|do|de|bana|karo|कर|में|दे|दो|बना|करो|it|this|please))*[.!?।]*$""")
        fun parse(raw: String): DraftEdit? {
            val value = raw.trim()
            val regional = value.trimEnd('।', '.', '!', '?')
            val translation = Regex("""(?i)^(?:(?:please|isko|ise|इसे|इसको|translate|this|it|in|into|to|write)\s+)*(hindi|हिंदी|हिन्दी|english|इंग्लिश)(?:\s+(?:mein|me|में|likho|likh|likhdo|लिखो|लिख|kar|kr|karo|karna|do|de|कर|दो|दे|करो|please))*$""")
                .matchEntire(regional)
            if (translation != null) {
                val hindi = translation.groupValues[1].lowercase() in setOf("hindi", "हिंदी", "हिन्दी")
                return DraftEdit(rewrite = if (hindi) "Translate it to Hindi in Devanagari." else "Translate it to English.")
            }
            val tone = Regex("""(?i)^(?:please )?(?:make|rewrite|rephrase) (?:it|this|this message|the draft) (?:sound |more |in a )*(polite|formal|friendly|professional|casual|concise|respectful)(?: tone| style)?$""").matchEntire(regional)
            if (tone != null) return DraftEdit(rewrite = "Make it " + tone.groupValues[1].lowercase() + ", preserving its language.")
            val localized = when (regional) {
                "इंग्रजीत कर", "ஆங்கிலத்தில் மாற்று", "ఇంగ్లీషులోకి మార్చు", "ইংরেজিতে করো", "અંગ્રેજીમાં કરો",
                "ಇಂಗ್ಲಿಷ್‌ಗೆ ಬದಲಿಸಿ", "ഇംഗ്ലീഷിലാക്കൂ", "ਅੰਗਰੇਜ਼ੀ ਵਿੱਚ ਕਰੋ", "ଇଂରାଜୀରେ କର" -> "Translate it to English."
                "लहान कर", "சுருக்கவும்", "చిన్నగా చేయి", "ছোট করো", "ટૂંકું કરો", "ಚಿಕ್ಕದಾಗಿ ಮಾಡಿ",
                "ചുരുക്കൂ", "ਛੋਟਾ ਕਰੋ", "ଛୋଟ କର" -> "Shorten it, preserving its language."
                "औपचारिक करा", "முறையாக மாற்று", "అధికారికంగా మార్చు", "আনুষ্ঠানিক করো", "ઔપચારિક બનાવો",
                "ಔಪಚಾರಿಕವಾಗಿ ಮಾಡಿ", "ഔപചാരികമാക്കൂ", "ਰਸਮੀ ਬਣਾਓ", "ଔପଚାରିକ କର" -> "Make it professional, preserving its language."
                else -> null
            }
            if (localized != null) return DraftEdit(rewrite = localized)
            change.matchEntire(value)?.let {
                val instruction = when (it.groupValues[1].lowercase()) {
                    "professional", "प्रोफेशनल", "प्रोफ़ेशनल" -> "Make it professional, preserving its language."
                    "english", "इंग्लिश", "अंग्रेज़ी", "अंग्रेजी" -> "Translate it to English."
                    else -> "Shorten it, preserving its language."
                }
                return DraftEdit(rewrite = instruction)
            }
            val text = chatDictate.matchEntire(value)?.groupValues?.get(1)?.trim()
                ?: dictate.matchEntire(value)?.groupValues?.get(1)?.trim() ?: return null
            if (text.isEmpty() || Regex("""(?i)^(?:an? |the )?(?:e-?mail|mail)\b""").containsMatchIn(text)) return null
            if (messageLead.containsMatchIn(text)) return null
            return DraftEdit(literal = text)
        }

        fun needsMessageText(raw: String) = emptyMessageRequest.matches(raw.trim())
        fun response(raw: String, awaitingExactMessage: Boolean): DraftEdit? {
            val value = raw.trim()
            if (!awaitingExactMessage || value.isEmpty() || value.length >= 2000) return parse(value)
            return DraftEdit(literal = value)
        }
    }
}

internal data class DraftTarget(val screen: LiveScreen, val field: IndexedNode) {
    fun match(fresh: LiveScreen, expected: String = field.text): IndexedNode? {
        if (!ChatMemory.identifiable(fresh) || !screen.sameDestination(fresh) || screen.editor() != field) return null
        if (ChatMemory.chat(fresh.pkg) && !ChatMemory.composer(field)) return null
        return fresh.editor()?.takeIf {
            it.resourceId == field.resourceId && it.className == field.className &&
                it.text == expected && (it.resourceId.isNotBlank() || it.hint == field.hint && it.focused == field.focused)
        }
    }
}

internal enum class LaunchState { WAIT, CHOOSE, READY }
internal object Execution {
    fun launch(screen: LiveScreen, target: String): LaunchState = when {
        screen.chooser -> LaunchState.CHOOSE
        target.isNotBlank() && !ScreenPolicy.banking(target) && screen.matchesLaunch(target) -> LaunchState.READY
        else -> LaunchState.WAIT
    }

    fun moreThanLaunch(goal: String) = Regex("""(?i)\b(?:and|then|aur|phir|search|play|find|type|write|call|message|send|likh|dhundho|chalao|jake)\b|चलाओ|खोज|लिख|भेज|ढूंढ|और |फिर """).containsMatchIn(goal)
    fun youtubePlayer(pkg: String, nodes: List<IndexedNode>): Boolean {
        if (pkg != "com.google.android.youtube") return false
        return nodes.any { node ->
            val id = node.resourceId.substringAfterLast('/').lowercase()
            node.visible && !id.contains("mini") && (id in setOf("player_view", "watch_player", "player_control_play_pause_replay_button") ||
                (node.description.equals("Pause", true) && id.contains("player")))
        }
    }

    fun playing(pkg: String, nodes: List<IndexedNode>, query: String, audioActive: Boolean): Boolean {
        if (!youtubePlayer(pkg, nodes)) return false
        val title = nodes.any { node ->
            node.visible && !node.editable && Regex("(?i)title|player|metadata|watch").containsMatchIn(node.resourceId) &&
                !Regex("(?i)related|suggest|thumbnail|mini|recommend|search|ad_slot").containsMatchIn(node.resourceId) &&
                node.labels.any { VoiceShortcuts.videoResult(it, "video_title", query) }
        }
        val paused = nodes.any { it.visible && it.resourceId.contains("player") && it.description.equals("Play", true) }
        val pauseControl = nodes.any { it.visible && it.resourceId.contains("player") &&
            Regex("(?i)^(pause|रोकें|थांबवा|இடைநிறுத்து|ವಿರಾಮ|താൽക്കാലികമായി നിർത്തുക)$").matches(it.description) }
        return title && !paused && (pauseControl || audioActive)
    }

    fun canDismissKeyboard(screen: LiveScreen, covered: Boolean, editing: Boolean) =
        covered && !editing && screen.keyboard && !screen.dialog && !screen.chooser && screen.pkg.isNotBlank() &&
            !ScreenPolicy.banking(screen.pkg)
}
