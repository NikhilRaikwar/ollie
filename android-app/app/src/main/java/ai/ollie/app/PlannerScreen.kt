package ai.ollie.app

import org.json.JSONArray
import org.json.JSONObject

internal object PlannerScreen {
    private val code = Regex("""(?:\p{N}[ -]?){4,}""")
    private val chat = Regex("(?i)whatsapp|telegram|instagram|messag|messenger|signal|gmail|android.gm$")
    private val newConversationControl = Regex("(?i)^(?:new\\s+(?:chat|message|conversation)|compose|start\\s+(?:a\\s+)?(?:new\\s+)?chat|नई चैट|नया चैट|नया संदेश|புதிய அரட்டை|ಹೊಸ ಚಾಟ್|പുതിയ ചാറ്റ്|కొత్త చాట్|নতুন চ্যাট|નવી ચેટ|ਨਵੀਂ ਚੈਟ|نیا چیٹ)$")
    private val explicitNewConversation = Regex("(?i)\\b(?:new chat|new message|new conversation|start a chat|start a new chat|compose a new message)\\b")
    private val localizedNewConversation = listOf("नई चैट", "नया चैट", "नया संदेश", "புதிய அரட்டை", "ಹೊಸ ಚಾಟ್", "പുതിയ ചാറ്റ്", "కొత్త చాట్", "নতুন চ্যাট", "નવી ચેટ", "ਨਵੀਂ ਚੈਟ", "نیا چیٹ")
    val search = Regex("(?i)search(?: files)?|find|look for|शोधा|ಹುಡುಕಿ|തിരയുക|వెతకండి|खोजें|ਖੋਜੋ|શોધો|ଖୋଜନ୍ତୁ|खोज|ढूंढ|शोध|தேடு|தேட|వెత|খুঁজ|অনুসন্ধান|সার্চ|શોધ|ಹುಡು|തിരയ|തിരയുക|ਖੋਜ|ਲੱਭ|ଖୋଜ")
    private val navigation = Regex("(?i)search|new chat|back|more options|compose|chat|message|to|subject|खोजें|शोधा|ಹುಡುಕಿ|തിരയുക|தேடு|వెతకండి|সার্চ|શોધો|ਖੋਜ|ଖୋଜ")
    fun safe(text: String) = !ScreenPolicy.protectedLabel(text) && !code.containsMatchIn(text)

    fun select(pkg: String, nodes: List<IndexedNode>, goal: String): List<IndexedNode> {
        if (pkg.isBlank() || ScreenPolicy.banking(pkg)) return emptyList()
        val privateChat = chat.containsMatchIn(pkg)
        val terms = goal.lowercase().split(' ').filter { it.length >= 3 }
        return nodes.mapNotNull { n ->
            if (!n.visible || !n.enabled || !safe(n.resourceId.substringAfterLast('/')) ||
                !safe(n.hint) || !safe(n.description)) return@mapNotNull null
            if (n.editable) return@mapNotNull n.copy(text = "", description = "", hint = when {
                n.hint.isNotBlank() -> n.hint.take(60)
                n.description.length <= 40 && search.matches(n.description) -> n.description
                else -> ""
            })
            if (!safe(n.text)) return@mapNotNull null
            fun allowed(s: String): Boolean {
                val askedForNewChat = explicitNewConversation.containsMatchIn(goal) || localizedNewConversation.any { goal.contains(it, true) }
                if (privateChat && newConversationControl.matches(s.trim()) && !askedForNewChat) return false
                return navigation.matches(s) || s.length >= 2 && goal.contains(s, true)
            }
            val requested = n.labels.any(::allowed) || (!privateChat && n.labels.any { search.containsMatchIn(it) || it.endsWith(".pdf", true) })
            if (privateChat && !requested && !n.scrollable) return@mapNotNull null
            if (!(goal.startsWith("Read this screen aloud") || n.clickable || n.checkable || n.scrollable ||
                    requested || n.labels.any { label -> terms.any { label.contains(it, true) } })) return@mapNotNull null
            fun trim(s: String) = if (!privateChat || allowed(s)) s.take(120) else ""
            n.copy(text = trim(n.text), description = trim(n.description), hint = "")
        }.sortedByDescending { it.focused || it.editable || it.checkable }.take(60)
    }

    fun changes(before: LiveScreen, after: LiveScreen): List<String> = buildList {
        if (before.pkg != after.pkg) add("app")
        if (before.window != after.window) add("window")
        if (before.title != after.title) add("title")
        if (before.keyboard != after.keyboard) add("keyboard")
        if (before.dialog != after.dialog) add("dialog")
        if (before.chooser != after.chooser) add("chooser")
        if (before.loading != after.loading) add("loading")
        if (before.editors.map { it.resourceId to it.focused } != after.editors.map { it.resourceId to it.focused }) add("editor")
    }

    fun project(snapshot: JSONObject, goal: String, state: JSONObject, history: JSONArray): JSONArray {
        val screen = ScreenIndex.context(snapshot)
        val last = history.optJSONObject(history.length() - 1)
        listOf("slots", "filled_fields", "raw_goal").forEach { state.remove(it) }
        state.put("screen", JSONObject().put("has_title", screen.title.isNotBlank())
            .put("current_app", screen.pkg)
            .put("chat_composer", ChatMemory.chat(screen.pkg) && ChatMemory.identifiable(screen) &&
                screen.editor()?.let(ChatMemory::composer) == true)
            .put("editable_field_available", screen.editor() != null)
            .put("title_matches_goal", screen.title.isNotBlank() && goal.contains(screen.title, true))
            .put("focused_editor", screen.editors.any { it.focused }).put("keyboard", screen.keyboard)
            .put("dialog", screen.dialog).put("chooser", screen.chooser).put("loading", screen.loading)
            .put("changed_since_last_step", last?.optJSONArray("screen_changes"))
            .put("previous_action", last?.optString("action")).put("verified", last?.optBoolean("verified")))
        val items = if (screen.chooser || Shield.active) emptyList() else select(screen.pkg, ScreenIndex.indexed(snapshot), goal)
        return JSONArray(items.map { n ->
            JSONObject().put("id", n.id).put("node_id", n.id).put("parent_id", n.parentId)
                .put("resource_id", n.resourceId.substringAfterLast('/')).put("className", n.className)
                .put("text", n.text).put("contentDescription", n.description).put("hint", n.hint)
                .put("editable", n.editable).put("clickable", n.clickable).put("scrollable", n.scrollable)
                .put("selected", n.selected).put("checkable", n.checkable).put("checked", n.checked).put("focused", n.focused)
        })
    }
}
