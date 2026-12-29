package ai.ollie.app

/** Only unambiguous, single requests bypass planning. Never execute an unreviewed call or send. */
internal object VoiceShortcuts {
    data class Video(val query: String, val play: Boolean)
    data class ContactRequest(val name: String, val draft: String? = null)
    private val youtube = """(?:you\s*tube|yt|यूट्यूब|यू ट्यूब)"""
    private val whatsapp = """(?:what['’]?s\s*app|wh?s(?:a|t)pp|watsapp|whstapp|व्हाट्स\s*[ऐए]प|वॉट्सऐप)"""
    fun whatsappDraftIntent(text: String) =
        Regex("(?i)$whatsapp").containsMatchIn(text) &&
            Regex("""(?i)\b(?:ko|write|type|likh\w*|msg|message|draft|text)\b|लिख|मैसेज|संदेश""").containsMatchIn(text) &&
            CallIntentRouter.channel(text) == null && !UniversalCommands.isShowMe(text)
    private val multiple = Regex("""(?i)\b(?:then|and then|phir|after that|instead|don't|don’t|not|mat|nahi)\b|फिर|मत |नहीं""")
    private fun clean(text: String) = text.trim().trimEnd('.', '?', '!', '।').replace(Regex("""\s+"""), " ")
    fun mayContinue(text: String): Boolean {
        val value = clean(text)
        return Regex("""(?i)^(?:please )?(?:open|launch|start|kholo|खोलो) .{1,48}$|^(?:youtube|yt|whatsapp|यूट्यूब|व्हाट्सएप)(?: पे| पर| pe| par)?$""").matches(value) &&
            !Regex("""(?i)\b(?:and|aur|play|search|call|send|message)\b|चलाओ|भेज""").containsMatchIn(value)
    }

    fun join(prefix: String, segment: String): String {
        val first = clean(prefix)
        val second = segment.trim()
        if (first.isEmpty() || second.startsWith(first, true) || FollowUp().stop(second)) return second
        if (first.equals(clean(second), true)) return second
        val left = first.split(" ")
        val right = second.split(" ")
        // Realtime segments sometimes share a few words across a pause.
        val shared = (minOf(left.size, right.size) downTo 1).firstOrNull { count ->
            left.takeLast(count).joinToString(" ").equals(right.take(count).joinToString(" "), true)
        } ?: 0
        return (left + right.drop(shared)).joinToString(" ").trim()
    }

    fun video(text: String): Video? {
        val goal = clean(text)
        if (multiple.containsMatchIn(goal) || Guard.blocked(goal) || CallIntentRouter.channel(goal) != null) return null
        val verb = "(play|search(?: for)?|find|चलाओ|बजाओ|सर्च करो)"
        val suffix = "(play(?: karo)?|chala(?:o| do)|baja(?:o| do)|search(?: karo)?|चलाओ|चला दो|बजाओ|सर्च करो)"
        val leading = Regex("""(?i)^(?:please )?(?:open )?$youtube(?: (?:pe|par|on|में|पर|पे|and|aur|खोलकर))? $verb (.+)$""").matchEntire(goal)
            ?: Regex("""(?i)^(?:please )?$verb (.+?) (?:on|in) $youtube$""").matchEntire(goal)
        val trailing = Regex("""(?i)^$youtube (?:pe |par |पर |पे |में )?(.+?) $suffix$""").matchEntire(goal)
        val (command, query) = when {
            leading != null -> leading.groupValues[1] to leading.groupValues[2]
            trailing != null -> trailing.groupValues[2] to trailing.groupValues[1]
            else -> return null
        }
        if (query.length !in 2..150 || Regex("""(?i)\b(?:and play|aur|send|message|whatsapp|open)\b|और|भेज""").containsMatchIn(query)) return null
        return Video(query, !Regex("(?i)search|find|सर्च").containsMatchIn(command))
    }

    private val excluded = Regex("""(?i)\b(?:sponsored|advertisement|ad|ads|shorts|filters?|subscribe|search|playlist|channel|options|more actions|premium)\b|विज्ञापन|फ़िल्टर|प्रायोजित""")
    private val metadata = Regex("""(?i)\b(?:views?|watching|ago|minutes?|seconds?|live|official)\b|\d+:\d\d|व्यू|मिनट|सेकंड|पहले""")
    fun videoResult(title: String, resource: String, query: String): Boolean {
        if (excluded.containsMatchIn(title) || Guard.blocked(title) || Guard.confirm(title)) return false
        if (Regex("(?i)search|filter|chip|toolbar|shorts|avatar|menu|ad_slot|sponsored").containsMatchIn(resource)) return false
        // Hindi possessives describe the requested song, not words required in its title.
        val subject = query.replace(Regex("""(?i)\s+(?:ka|ke|ki|का|के|की)\s+(?:gaana|gana|song|songs|गाना|गाने)$"""), "")
        val terms = subject.lowercase().split(Regex("""[^\p{L}\p{M}\p{N}]+""")).filter {
            it.length >= 2 && it !in setOf("song", "music", "video", "gaana", "गाना", "official", "the")
        }.distinct()
        val titleWords = title.lowercase().split(Regex("""[^\p{L}\p{M}\p{N}]+""")).toSet()
        val matched = terms.count { it in titleWords }
        if (terms.isEmpty() || matched != terms.size) return false
        return metadata.containsMatchIn(title) || Regex("(?i)video_title|thumbnail|video_renderer|video_card").containsMatchIn(resource)
    }

    fun contact(text: String): ContactRequest? {
        val goal = clean(text)
        if (multiple.containsMatchIn(goal) || Guard.blocked(goal)) return null
        val name = """([\p{L}\p{M}0-9.'’ -]{2,55}?)"""
        fun valid(label: String) = !Regex("""(?i)\b(?:me|him|her|it|on|via|and|or|aur|karo|please|whatsapp|telegram|instagram|phone|call|video|audio|message|send)\b|कॉल|फोन|करो|व्हाट्स|भेज|और""").containsMatchIn(label)
        val channel = CallIntentRouter.channel(goal)
        if (channel == CallChannel.PHONE) {
            val call = Regex("""(?i)^(?:please )?(?:call|dial|phone|कॉल) $name(?: (?:on|using|via) (?:my |the )?(?:normal |regular )?(?:phone|dialer|sim))?$""").matchEntire(goal)
                ?: Regex("""(?i)^$name (?:ko |को )?(?:phone|call|कॉल|फोन) (?:laga do|lagao|karo|kar do|करो|कर दो|लगाओ|लगा दो)$""").matchEntire(goal)
            return call?.groupValues?.get(1)?.takeIf(::valid)?.let { ContactRequest(it) }
        }
        val message = Regex("""(?i)^(?:please )?(?:send (?:a )?)?$whatsapp (?:message (?:to )?)?$name(?: saying | that |: |, )(.+)$""").matchEntire(goal)
            ?: Regex("""(?i)^(?:please )?(?:send (?:a )?)?(?:message|text) $name on $whatsapp(?: saying | that |: |, )(.+)$""").matchEntire(goal)
            ?: Regex("""(?i)^$whatsapp (?:pe|par|पर|पे) $name (?:ko|को) (?:message |मैसेज )?(?:karo |करो |bhejo |भेजो )(.+)$""").matchEntire(goal)
            ?: return null
        val recipient = message.groupValues[1].trim()
        val body = message.groupValues[2].trim()
        return if (valid(recipient) && body.length in 1..500) ContactRequest(recipient, body) else null
    }

    /** Parses a message request with optional body so an already-open, matching chat can be reused. */
    fun currentChatMessage(text: String): ContactRequest? {
        val goal = clean(text).replace(Regex("""(?i)^(?:hey|hello|hi)\s+ollie[, ]+"""), "")
        if (multiple.containsMatchIn(goal) || Guard.blocked(goal)) return null
        val name = """([\p{L}\p{M}0-9.'’ -]{2,55}?)"""
        val action = "(?:kar\\s+do|kar\\s+de|karo|kar|kr\\s*do|kr\\s*de|kr|bhej\\s+do|bhej\\s+de|bhejo|bhej|send|कर\\s+दो|कर\\s+दे|करो|कर|भेज\\s+दो|भेजो)"
        val write = """(?:write|type|likho|likh(?:\s*(?:do|de))?|लिख(?:\s+(?:दो|दे)|ो)?)"""
        val patterns = listOf(
            Regex("""(?i)^$whatsapp (?:pe|par|पर|पे) $name (?:ko|को) (?:message |मैसेज )?$write(?: (?:ki |कि )?(.+))?$""").matchEntire(goal),
            Regex("""(?i)^$name (?:ko|को) $whatsapp (?:pe|par|पर|पे) (?:message |मैसेज )?$write$""").matchEntire(goal),
            Regex("""(?i)^(?:please\s+)?$name\s+(?:ko|को)\s+$whatsapp\s+(?:pe|par|पर|पे)\s+(?:(?:message|msg|text|मैसेज|संदेश)\s+)?$write\s+(?:(?:ki|कि)\s+)?(.+)$""").matchEntire(goal),
            Regex("""(?i)^(?:please\s+)?$name\s+(?:ko|को)\s+(?:whatsapp\s+)?(?:message|msg|text|मैसेज|संदेश)\s+$action(?:\s+(.+))?$""").matchEntire(goal),
            Regex("""(?i)^(?:whatsapp\s+(?:pe|par|पर|पे)\s+)$name\s+(?:ko|को)\s+(?:message|msg|text)\s+$action(?:\s+(.+))?$""").matchEntire(goal),
        )
        val match = patterns.firstOrNull { it != null }
        if (match != null) {
            val recipient = match.groupValues[1].trim()
            if (recipient.isBlank() || Regex("(?i)\\b(?:call|phone|settings?|whatsapp|message|msg|text|open|send)\\b").containsMatchIn(recipient)) return null
            return ContactRequest(recipient, match.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() })
        }
        val english = Regex("""(?i)^(?:please\s+)?(?:message|text|write|draft|compose)\s+(?:a\s+)?(?:message\s+)?(?:to|for)\s+$name(?:\s+(?:saying|that|:|,)\s*(.+))?$""").matchEntire(goal)
            ?: return null
        val recipient = english.groupValues[1].trim()
        if (recipient.isBlank() || Regex("(?i)\\b(?:call|phone|settings?|whatsapp|message|msg|text|open|send)\\b").containsMatchIn(recipient)) return null
        return ContactRequest(recipient, english.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() })
    }
}
