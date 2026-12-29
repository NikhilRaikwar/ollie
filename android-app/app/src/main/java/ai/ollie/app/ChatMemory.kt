package ai.ollie.app

/** Never put contact numbers, live chat titles or draft contents into planner memory. */
internal class ChatMemory {
    private var destination: Triple<String, Int, String>? = null
    private var draft: String? = null
    private var expires = 0L
    var request: VoiceShortcuts.ContactRequest? = null
        private set
    var selected: String? = null
        private set

    fun review(next: VoiceShortcuts.ContactRequest, now: Long) {
        clear()
        request = next
        expires = now + 60000
    }
    fun choose(number: String) { selected = number }
    fun pin(screen: LiveScreen, value: String, now: Long) {
        destination = Triple(screen.pkg, screen.window, screen.title)
        draft = value
        expires = now + 60000
    }
    fun allows(screen: LiveScreen, value: String, now: Long): Boolean {
        if (!identifiable(screen)) return false
        if (destination == null) return true
        return now < expires && destination == Triple(screen.pkg, screen.window, screen.title) && draft == value
    }
    fun correction(text: String, now: Long): VoiceShortcuts.ContactRequest? {
        val match = Regex("""(?i)^(?:(?:nahi|nahin|no|नहीं|नको|नाही|ಇಲ್ಲ|അല്ല|இல்லை|కాదు|না|ના|ਨਹੀਂ|ନା)[, ]+)?(?:dusre|doosre|dusra|दूसरे|दूसरा|the other|other|दुसरा|दुसरे|இன்னொரு|మరొక|অন্য|બીજા|ಬೇರೆ|മറ്റേ|ਦੂਜੇ|ଅନ୍ୟ) (.+?)(?: ko| को)?$""").matchEntire(text.trim()) ?: return null
        return request?.takeIf { now < expires }?.copy(name = match.groupValues[1].trim())
    }
    fun clear() { request = null; selected = null; draft = null; expires = 0; destination = null }

    companion object {
        fun chat(pkg: String) = Regex("whatsapp|instagram|telegram|messag|signal|messenger").containsMatchIn(pkg)
        fun matchesChatTitle(title: String, requested: String): Boolean {
            fun clean(value: String): String {
                var result = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
                    .replace(Regex("\\p{M}+"), "").lowercase()
                    .replace(Regex("(?i)(?:\\b(?:bhaiya|bhai|ji|sir|madam)\\b|(?:भैया|भाई|जी))\\s*$"), "")
                result = result.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
                return result
            }
            val visible = clean(title)
            val asked = clean(requested)
            return visible.isNotBlank() && asked.isNotBlank() && visible == asked
        }
        fun composer(field: IndexedNode) = Regex("(?i)(?:^|[^a-z])(?:entry|message|chat|reply|composer|compose)(?:[^a-z]|$)")
            .containsMatchIn((field.resourceId.substringAfterLast('/') + " " + field.hint + " " + field.description).replace('_', ' '))
        fun identifiable(screen: LiveScreen) = !screen.dialog && !screen.chooser &&
            (!chat(screen.pkg) || screen.title.trim().lowercase() !in setOf("", "whatsapp", "chats", "messages", "instagram", "telegram", "search", "new chat") ||
                screen.editor()?.let { it.focused && composer(it) } == true)
        fun safeDraftTarget(screen: LiveScreen, field: IndexedNode, origin: DraftTarget?): Boolean =
            identifiable(screen) && (!chat(screen.pkg) || composer(field)) && (origin == null || origin.match(screen) != null)
        fun matches(title: String, person: ContactActions.Match, unique: Boolean): Boolean {
            if (title.isBlank()) return false
            if (unique && title.trim().equals(person.name.trim(), true)) return true
            fun digits(s: String) = s.filter(Char::isDigit).let { if (it.length == 12 && it.startsWith("91")) it.drop(2) else it }
            return title.all { it.isDigit() || it in "+ ()-" } && digits(title).length >= 10 && digits(title) == digits(person.number)
        }
        fun candidates(name: String): List<String> {
            val plain = name.trim().lowercase().removeSuffix(" bhaiya").removeSuffix(" भाईया").removeSuffix(" भैया")
            return listOf(name, plain, plain.replace("ee", "i").replace("aa", "a").replace("w", "v"),
                plain.replace("i", "ee"), plain.replace("v", "w")).filter { it.length >= 2 }.distinct()
        }
        fun openChat(text: String): VoiceShortcuts.ContactRequest? {
            val name = Regex("""(?i)^(?:open (?:the )?(?:whatsapp )?chat (?:with |of )?(.+)|(.+?) (?:ki|की) (?:whatsapp |व्हाट्सऐप )?(?:chat|चैट) (?:kholo|खोलो|open karo))$""")
                .matchEntire(text.trim())?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() } ?: return null
            return VoiceShortcuts.ContactRequest(name, "")
        }
    }
}
