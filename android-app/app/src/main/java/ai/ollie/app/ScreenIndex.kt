package ai.ollie.app

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** Snapshot IDs are temporary. A live node must still match its recorded identity. */
internal class ScreenIndex {
    private data class Ref(val pkg: String, val window: Int, val path: List<Int>, val node: IndexedNode)
    private val sequence = AtomicLong()
    private val refs = object : LinkedHashMap<String, Ref>(1024, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ref>?): Boolean = size > 6000
    }

    private fun describe(node: AccessibilityNodeInfo, id: String, parent: String): IndexedNode {
        val privateField = node.isPassword || listOf("password", "otp", "pin").any { node.viewIdResourceName.orEmpty().contains(it, true) }
        return IndexedNode(
            id, node.viewIdResourceName.orEmpty(),
            if (privateField) "" else node.text?.toString().orEmpty().take(2000),
            if (privateField) "" else node.contentDescription?.toString().orEmpty().take(300),
            if (Build.VERSION.SDK_INT >= 26 && !privateField) node.hintText?.toString().orEmpty().take(300) else "",
            node.className?.toString().orEmpty(), parent, node.isEditable && !privateField, node.isClickable,
            node.isScrollable, node.isCheckable, if (node.isCheckable) node.isChecked else null,
            node.isFocused, node.isVisibleToUser, node.isEnabled,
        )
    }

    fun snapshot(root: AccessibilityNodeInfo?): JSONObject {
        if (root == null) return JSONObject().put("package", "").put("nodes", JSONArray())
        val pkg = root.packageName?.toString().orEmpty()
        val version = sequence.incrementAndGet()
        val nodes = JSONArray()
        var visited = 0
        fun visit(node: AccessibilityNodeInfo, path: List<Int>, parent: String) {
            if (++visited > 1200 || nodes.length() >= 250 || path.size > 30) return
            val id = "s" + version + ":n" + visited
            val item = describe(node, id, parent)
            val useful = item.labels.isNotEmpty() || item.editable || item.clickable || item.scrollable || item.checkable
            var childParent = parent
            if (useful && item.visible && item.enabled) {
                refs[id] = Ref(pkg, root.windowId, path, item)
                val bounds = Rect().also(node::getBoundsInScreen)
                nodes.put(JSONObject().put("id", id).put("node_id", id).put("resource_id", item.resourceId)
                    .put("parent_id", parent).put("text", item.text).put("contentDescription", item.description)
                    .put("hint", item.hint).put("hintText", item.hint).put("className", item.className)
                    .put("editable", item.editable).put("clickable", item.clickable).put("scrollable", item.scrollable)
                    .put("checkable", item.checkable).put("checked", item.checked ?: JSONObject.NULL)
                    .put("focused", item.focused).put("visible", item.visible).put("enabled", item.enabled)
                    .put("bounds", JSONArray().put(bounds.left).put(bounds.top).put(bounds.right).put(bounds.bottom)))
                childParent = id
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                visit(child, path + i, childParent)
                if (Build.VERSION.SDK_INT < 33) {
                    @Suppress("DEPRECATION")
                    child.recycle()
                }
            }
        }
        visit(root, emptyList(), "")
        return JSONObject().put("package", pkg).put("window", root.className?.toString().orEmpty()).put("nodes", nodes)
    }

    fun recorded(id: String): IndexedNode? = refs[id]?.node

    fun live(root: AccessibilityNodeInfo?, id: String, afterAction: Boolean = false): AccessibilityNodeInfo? {
        val ref = refs[id] ?: return null
        if (root == null || root.packageName?.toString() != ref.pkg || root.windowId != ref.window) return null
        var current = root
        for (index in ref.path) current = current?.getChild(index) ?: return null
        val node = current ?: return null
        val fresh = describe(node, id, ref.node.parentId)
        val old = ref.node
        if (!fresh.visible || !fresh.enabled || fresh.className != old.className ||
            fresh.resourceId != old.resourceId || fresh.editable != old.editable || fresh.checkable != old.checkable) return null
        val sameLabels = fresh.labels == old.labels
        val stableCheck = afterAction && old.checkable && old.resourceId.isNotBlank()
        val stableEditable = afterAction && old.editable && (old.resourceId.isNotBlank() ||
            (old.hint.isNotBlank() && old.hint == fresh.hint))
        if (!sameLabels && !stableEditable && !stableCheck) return null
        return node
    }

    fun bind(root: AccessibilityNodeInfo?, id: String?, label: String?, editable: Boolean): String? {
        if (root == null) return null
        if (!id.isNullOrBlank() && id != "null") {
            val ref = refs[id] ?: return null
            if (root.packageName?.toString() != ref.pkg) return null
            if (NodeMatching.resolve(listOf(ref.node), id, label, editable) == null) return null
            if (live(root, id) != null) return id
            val matches = indexed(snapshot(root)).filter {
                it.className == ref.node.className && it.resourceId == ref.node.resourceId &&
                    it.labels.isNotEmpty() && it.labels == ref.node.labels && it.editable == ref.node.editable
            }
            return matches.singleOrNull()?.id?.takeIf { live(root, it) != null }
        }
        val snapshot = snapshot(root)
        val candidates = indexed(snapshot)
        return NodeMatching.resolve(candidates, null, label, editable)?.id?.takeIf { live(root, it) != null }
    }

    companion object {
        fun indexed(snapshot: JSONObject): List<IndexedNode> {
            val array = snapshot.optJSONArray("nodes") ?: return emptyList()
            return (0 until array.length()).mapNotNull { i ->
                val n = array.optJSONObject(i) ?: return@mapNotNull null
                IndexedNode(n.optString("id"), n.optString("resource_id"), n.optString("text"),
                    n.optString("contentDescription"), n.optString("hint"), n.optString("className"),
                    n.optString("parent_id"), n.optBoolean("editable"), n.optBoolean("clickable"),
                    n.optBoolean("scrollable"), n.optBoolean("checkable"),
                    if (n.isNull("checked")) null else n.optBoolean("checked"), n.optBoolean("focused"),
                    n.optBoolean("visible", true), n.optBoolean("enabled", true))
            }
        }

        fun signature(snapshot: JSONObject?): String {
            if (snapshot == null) return ""
            val time = Regex("""\b\d{1,2}:\d{2}(:\d{2})?\b""")
            val labels = indexed(snapshot).map { n ->
                listOf(n.resourceId, n.className, n.text, n.description, n.hint, n.checked.toString(), n.focused.toString())
                    .joinToString("|").lowercase().replace(time, "<time>")
            }.sorted().joinToString("\n")
            return snapshot.optString("package") + "|" + snapshot.optString("window") + "|" + labels.hashCode()
        }
    }
}
