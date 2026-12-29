package ai.ollie.app

import java.net.URI
import java.net.URLDecoder

/** Local evidence only. Never send the browser address or document title to a log. */
internal object Outcome {
    private val question = Regex("""(?i)^(?:how (?:do|can|to)|what (?:is|are)|where (?:do|can)|why |explain |kaise |kya hai|कैसे|क्या है|எப்படி|என்ன|ఎలా|ఏమిటి|ಹೇಗೆ|ಏನು|কীভাবে|কি |કેવી રીતે|શું|എങ്ങനെ|എന്ത്|ਕਿਵੇਂ|ਕੀ |କିପରି|କଣ|काय |कसे )""")
    fun question(goal: String) = question.containsMatchIn(goal.trim()) &&
        !Guard.blocked(goal) && !UniversalCommands.isShowMe(goal)

    private val address = Regex("(?i)url_bar|urlbar|address_bar|location_bar|mozac_browser_toolbar_url_view|omnibox")
    private fun uri(value: String): URI? = runCatching {
        val raw = value.trim()
        URI(if ("://" in raw) raw else "https://$raw").normalize().takeIf {
            it.scheme.lowercase() in setOf("http", "https") && it.host != null && it.userInfo == null
        }
    }.getOrNull()

    fun browser(nodes: List<IndexedNode>, action: String, url: String, query: String): Boolean {
        val expected = uri(url)
        return nodes.filter { it.visible && !it.focused && address.containsMatchIn(it.resourceId) }.any { node ->
            val visible = node.text.trim()
            if (action == "web_search" && query.isNotBlank() && visible.equals(query, true)) return@any true
            val actual = uri(visible) ?: return@any false
            fun host(u: URI) = u.host.lowercase().removePrefix("www.")
            if (action == "open_url") {
                expected != null && host(expected) == host(actual) && expected.port == actual.port &&
                    (expected.scheme != "https" || actual.scheme == "https") &&
                    expected.rawPath.trimEnd('/') == actual.rawPath.trimEnd('/') &&
                    (expected.rawQuery == null || expected.rawQuery == actual.rawQuery) &&
                    (expected.rawFragment == null || expected.rawFragment == actual.rawFragment)
            } else {
                val youtube = action == "search_youtube"
                val domain = if (youtube) setOf("youtube.com", "m.youtube.com") else setOf("google.com","google.co.in")
                val param = if (youtube) "search_query" else "q"
                host(actual) in domain && actual.path == (if (youtube) "/results" else "/search") &&
                    query.isNotBlank() && actual.rawQuery.orEmpty().split('&').any {
                        it.substringBefore('=') == param &&
                            URLDecoder.decode(it.substringAfter('=', ""), "UTF-8").equals(query, true)
                    }
            }
        }
    }

    private val file = Regex("""(?i).+\.(pdf|docx?|xlsx?|pptx?|odf|ods|odp|txt|jpe?g|png)$""")
    fun document(label: String) = file.matches(label.trim())
    fun searchedDocument(label: String, query: String): Boolean {
        if (!document(label) || query.isBlank()) return false
        if (document(query)) return label.trim().equals(query.trim(), true)
        val separator = Regex("""[^\p{L}\p{M}\p{N}]+""")
        val words = label.substringBeforeLast('.').lowercase().split(separator)
        val required = query.lowercase().split(separator).filter { it.isNotBlank() && it !in setOf("card", "file", "document") }
        return required.isNotEmpty() && required.all { it in words }
    }

    fun reached(label: String, before: LiveScreen, after: LiveScreen, nodes: List<IndexedNode>): Boolean {
        if (label.isBlank() || after.chooser || after.loading || after.dialog || after.pkg.isBlank() ||
            ScreenPolicy.banking(after.pkg)) return false
        val document = document(label)
        if (!document && before.pkg != after.pkg) return false
        if (after.title.equals(label, true) && (!before.title.equals(label, true) || before.pkg != after.pkg)) return true
        return nodes.any { node ->
            node.visible && !node.editable && node.labels.any { it.equals(label, true) } &&
                if (document) Regex("(?i)toolbar_title|document_title|viewer_title|file_title|action_bar_title").containsMatchIn(node.resourceId)
                else node.selected
        }
    }

    fun requestedTab(goal: String, label: String): Boolean {
        if (label.isBlank()) return false
        val name = Regex.escape(label.trim())
        return Regex("""(?i)(?:please )?(?:open|select|switch to|go to|tap)(?: the)? $name(?: tab| page| section)?|$name (?:खोलो|खोल दो|kholo|उघडा|ತೆರೆಯಿರಿ|തുറക്കുക|திறக்கவும்|తెరవండి|খুলুন|ખોલો|ਖੋਲ੍ਹੋ|ଖୋଲନ୍ତୁ)""")
            .matches(goal.trim().trimEnd('.', '!', '।'))
    }
}
