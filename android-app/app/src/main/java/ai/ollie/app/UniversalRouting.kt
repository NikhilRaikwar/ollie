package ai.ollie.app

import java.util.Locale

/** Conservative normalization of common dictated email domains. */
internal object EmailAddress {
    private val candidate = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+""")
    private val valid = Regex("""^[A-Za-z0-9._%+\-]+@[A-Za-z0-9\-]+(?:\.[A-Za-z0-9\-]+)+$""")
    private val domains = mapOf("gmailcom" to "gmail.com", "yahoocom" to "yahoo.com", "outlookcom" to "outlook.com")

    fun normalize(raw: String): String? {
        val value = raw.trim().trimEnd('.', ',', ';', '!', '?')
        val at = value.lastIndexOf('@')
        if (at < 1) return null
        val domain = value.substring(at + 1)
        val normalized = value.substring(0, at + 1) + (domains[domain.lowercase(Locale.ROOT)] ?: domain)
        return normalized.takeIf { valid.matches(it) }
    }

    fun candidates(text: String): List<String> = candidate.findAll(text).map { it.value.trimEnd('.') }.toList()
    fun fromText(text: String): String? = candidates(text).singleOrNull()?.let(::normalize)
    fun withoutAddresses(text: String): String = candidate.replace(text, " ")
}

internal object UniversalCommands {
    private val emailWords = Regex("""(?i)\b(email|e-mail|mail)\b|ईमेल|मेल|मसौदा""")
    private val composeWords = Regex("""(?i)\b(draft|compose|write|likho|likhna|banao|bhej(?:o|do)?|send)\b|लिख|बना|भेज""")
    private val stopOrCommand = Regex("""(?i)^\s*(stop|ruk|ruko|bas|cancel|open|launch|kholo|रुको|बस|खोलो)\b""")
    private val wifi = Regex("""(?i)^\s*(?:please\s+)?(?:(?:settings\s+(?:me|mein)\s+)?)(?:wi[\s-]?fi|वाइ[\s-]?फाइ|वाई[\s-]?फाई)\s+(?:ko\s+)?(on|off|enable|disable|chalu|band|चालू|बंद)(?:\s+(?:kar(?:o|do)?|kro(?:do)?|kr(?:o|do)?|कर|करो|करदो))?[.!?\s]*$|^\s*(?:turn|switch)\s+(on|off)\s+wi[\s-]?fi[.!?\s]*$""")

    fun isEmailDraft(text: String, appIsEmailHandler: Boolean = false): Boolean {
        val clean = EmailAddress.withoutAddresses(text)
        val hasAddress = EmailAddress.candidates(text).isNotEmpty()
        val compose = composeWords.containsMatchIn(clean)
        return (emailWords.containsMatchIn(clean) || hasAddress || (appIsEmailHandler && compose)) && (compose || hasAddress)
    }

    fun isNewCommand(text: String): Boolean = stopOrCommand.containsMatchIn(EmailAddress.withoutAddresses(text))
    fun wifiDesired(text: String): Boolean? {
        val match = wifi.matchEntire(text) ?: return null
        val word = (match.groups[1]?.value ?: match.groups[2]?.value).orEmpty().lowercase(Locale.ROOT)
        return word in setOf("on", "enable", "chalu", "चालू")
    }

    fun appMention(text: String, labels: List<String>): String? {
        val clean = EmailAddress.withoutAddresses(text).trim()
        val matches = labels.distinctBy { it.lowercase(Locale.ROOT) }.filter { label ->
            if (label.isBlank()) return@filter false
            val pattern = """(?i)(?<![\p{L}\p{N}@.])""" + Regex.escape(label) + """(?![\p{L}\p{N}@.])"""
            Regex(pattern).findAll(clean).any { match ->
                val before = clean.substring(0, match.range.first).trim()
                val after = clean.substring(match.range.last + 1).trim()
                val locative = Regex("""(?i)^(pe|par|mein|me|में|पर|kholo|khol|open|app)\b""").containsMatchIn(after)
                val prefix = Regex("""(?i)\b(open|launch|in|on|using|via|use)\s*$""").containsMatchIn(before)
                val first = before.isEmpty() && !Regex("""(?i)^(draft|compose|mail|email|message|write)\b""").containsMatchIn(after)
                first || locative || prefix
            }
        }
        return matches.singleOrNull()
    }
}

internal data class IndexedNode(
    val id: String, val resourceId: String = "", val text: String = "", val description: String = "",
    val hint: String = "", val className: String = "", val parentId: String = "",
    val editable: Boolean = false, val clickable: Boolean = false, val scrollable: Boolean = false,
    val checkable: Boolean = false, val checked: Boolean? = null, val focused: Boolean = false,
    val visible: Boolean = true, val enabled: Boolean = true,
) {
    val labels: List<String> get() = listOf(text, description, hint).map { it.trim() }.filter { it.isNotEmpty() }
}

internal object NodeMatching {
    private fun normalized(s: String) = s.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")
    fun resolve(nodes: List<IndexedNode>, id: String?, label: String?, editable: Boolean = false): IndexedNode? {
        val available = nodes.filter { it.visible && it.enabled && (!editable || it.editable) }
        val name = label?.takeUnless { it.isBlank() || it == "null" }?.let(::normalized)
        val namedId = id?.takeUnless { it.isBlank() || it == "null" }
        if (namedId != null) {
            val node = available.singleOrNull { it.id == namedId } ?: return null
            if (name != null && node.labels.none { normalized(it) == name } &&
                node.resourceId.substringAfterLast('/').let(::normalized) != name) return null
            return node
        }
        if (name == null) return null
        return available.filter { node -> node.labels.any { normalized(it) == name } }.singleOrNull()
    }

    fun verifiedType(expected: String, actual: String): Boolean =
        expected.isNotBlank() && actual.trim().replace(Regex("""\s+"""), " ") == expected.trim().replace(Regex("""\s+"""), " ")

    fun verifiedToggle(desired: Boolean, checked: Boolean?, actual: Boolean?): Boolean =
        checked == desired && actual == desired
}
