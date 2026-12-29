package ai.ollie.app

/** Explicit requests concerning only the current field, never instructions to launch or submit. */
internal data class DraftEdit(val literal: String? = null, val rewrite: String? = null) {
    companion object {
        private val dictate = Regex("""(?is)^(?:please\s+)?(?:(?:yahan|yaha|here|यहाँ|यहां|isme|इसमें)\s+)?(?:type|write|likh(?:o)?|लिखो?|टाइप)(?:\s+(?:de|do|karo|kar do|kar de|kr do|kr de|कर दो|कर दे|करो|दे|दो))?(?:\s+(?:ki|कि))?[\s,:]+(.+)$""")
        private val change = Regex("""(?i)^(?:(?:please|make|it|this|this message|translate|to|into|isko|ise|thoda|इसे|इसको|थोड़ा|और|more|in)\s+)*(english|अंग्रेज़ी|अंग्रेजी|इंग्लिश|professional|प्रोफेशनल|प्रोफ़ेशनल|short(?:er|en)?|छोटा|शॉर्ट)(?:\s+(?:me|mein|kar|kr|do|de|bana|karo|कर|में|दे|दो|बना|करो|it|this|please))*[.!?।]*$""")
        fun parse(raw: String): DraftEdit? {
            val value = raw.trim()
            change.matchEntire(value)?.let {
                val instruction = when (it.groupValues[1].lowercase()) {
                    "professional", "प्रोफेशनल", "प्रोफ़ेशनल" -> "Make it professional, preserving its language."
                    "english", "इंग्लिश", "अंग्रेज़ी", "अंग्रेजी" -> "Translate it to English."
                    else -> "Shorten it, preserving its language."
                }
                return DraftEdit(rewrite = instruction)
            }
            val text = dictate.matchEntire(value)?.groupValues?.get(1)?.trim() ?: return null
            if (text.isEmpty() || Regex("""(?i)^(?:an? |the )?(?:e-?mail|mail)\b""").containsMatchIn(text)) return null
            return DraftEdit(literal = text)
        }
    }
}

internal data class DraftTarget(val screen: LiveScreen, val field: IndexedNode) {
    fun match(fresh: LiveScreen, expected: String = field.text): IndexedNode? {
        if (!ChatMemory.identifiable(fresh) || !screen.sameDestination(fresh) || screen.editor() != field) return null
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
