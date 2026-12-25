package ai.ollie.app

import org.json.JSONObject

/** Short-lived in-process state that survives Compose/dialog transitions during confirmation. */
object PendingActionController {
    @Volatile private var serializedAction: String? = null

    @Synchronized
    fun save(action: JSONObject) {
        serializedAction = action.toString()
    }

    @Synchronized
    fun current(): JSONObject? = serializedAction?.let { runCatching { JSONObject(it) }.getOrNull() }

    @Synchronized
    fun clear() {
        serializedAction = null
    }
}
