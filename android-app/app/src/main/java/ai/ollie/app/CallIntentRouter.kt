package ai.ollie.app

import java.util.Locale

internal enum class CallChannel { PHONE, WHATSAPP, TELEGRAM, INSTAGRAM }

/** Picks a calling app from the whole request; a social app is used only when named positively. */
internal object CallIntentRouter {
    private val callIntent = Regex(
        "(?i)\\b(?:call|calling|dial|phone\\s+(?:call|kar(?:o|na)?|laga(?:o|na)?|lagwa(?:o|do|na)?|kara)|" +
            "make\\s+(?:a\\s+)?call|voice\\s+call|audio\\s+call|video\\s+call|" +
            "baat\\s+(?:kar(?:o|na)?|karwa(?:o|na)?))\\b|" +
            "कॉल|फोन\\s*(?:कर|लग)|அழை|கால்\\s*செய்|కాల్\\s*చేయి|ಕರೆ\\s*ಮಾಡ|" +
            "કૉલ\\s*કરો|কল\\s*কর|ਕਾਲ\\s*ਕਰ|କଲ୍\\s*କର",
    )
    private val channelAliases = mapOf(
        CallChannel.WHATSAPP to listOf("whatsapp", "what's app", "whats app", "watsapp", "व्हाट्सएप", "व्हाट्सऐप", "वॉट्सऐप"),
        CallChannel.TELEGRAM to listOf("telegram", "telegram x"),
        CallChannel.INSTAGRAM to listOf("instagram", "insta"),
        CallChannel.PHONE to listOf("phone", "dialer", "regular call", "normal call", "mobile call", "sim call"),
    )

    fun channel(text: String): CallChannel? {
        val value = UniversalCommands.normalizeNoisy(text).lowercase(Locale.ROOT)
        if (!callIntent.containsMatchIn(value)) return null
        val positive = channelAliases.flatMap { (channel, aliases) ->
            aliases.filter { alias -> containsAlias(value, alias) && !isNegated(value, alias) }
                .map { channel }
        }.distinct()
        return when (positive.size) {
            0 -> CallChannel.PHONE
            1 -> positive.single()
            else -> null // Conflicting channel requests need a human clarification.
        }
    }

    private fun containsAlias(text: String, alias: String): Boolean =
        Regex("(?i)(?<![\\p{L}\\p{N}])${Regex.escape(alias)}(?![\\p{L}\\p{N}])").containsMatchIn(text)

    private fun isNegated(text: String, alias: String): Boolean {
        val escaped = Regex.escape(alias)
        val before = Regex("(?i)(?:\\bnot|\\bnever|\\bwithout|\\bdon't use|\\bdont use|\\bnahi|\\bnahin|\\bmat|नहीं|मत|இல்லை|కాదు|ಇಲ್ಲ)\\s+(?:the\\s+)?$escaped\\b")
        val after = Regex("(?i)\\b$escaped\\s+(?:nahi|nahin|mat|not|nahi se|nahin se|नहीं|मत|இல்லை|కాదు|ಇಲ್ಲ)\\b")
        if (before.containsMatchIn(text) || after.containsMatchIn(text)) return true
        val aliasMatch = Regex("(?i)(?<![\\p{L}\\p{N}])$escaped(?![\\p{L}\\p{N}])").find(text) ?: return false
        val prefix = text.substring(0, aliasMatch.range.first).takeLast(90)
        val negator = Regex("(?i)\\b(?:not|never|without|nahi|nahin|mat)\\b|नहीं|मत|இல்லை|కాదు|ಇಲ್ಲ").findAll(prefix).lastOrNull() ?: return false
        val intervening = prefix.substring(negator.range.last + 1)
        return !Regex("(?i)\\b(?:but|instead|rather|use|using|via|on|pe|par)\\b").containsMatchIn(intervening)
    }
}
