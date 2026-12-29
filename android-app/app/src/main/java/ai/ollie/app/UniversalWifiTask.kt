package ai.ollie.app

import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.provider.Settings

internal object WifiSelection {
    private val wifi = Regex("""(?i)(?:\bwi[\s-]?fi\b|वाई[\s-]?फाई|वाइ[\s-]?फाइ|விவைபை|వైఫై|ವೈಫೈ|വൈഫൈ|વાઇફાઇ|ওয়াইফাই|ਵਾਈਫਾਈ|ୱାଇଫାଇ)""")
    fun select(nodes: List<IndexedNode>): IndexedNode? {
        val byId = nodes.associateBy { it.id }
        return nodes.filter { node ->
            if (!node.visible || !node.enabled || !node.checkable) return@filter false
            val labels = mutableListOf<String>()
            labels += node.labels
            var parent = byId[node.parentId]
            repeat(2) {
                parent?.let { labels += it.labels; parent = byId[it.parentId] }
            }
            labels.any { wifi.containsMatchIn(it) }
        }.singleOrNull()
    }

    fun shouldToggle(desired: Boolean, actual: Boolean?, checked: Boolean?): Boolean =
        actual != null && checked != null && actual == checked && actual != desired
}

internal object BluetoothSelection {
    private val bluetooth = listOf("bluetooth", "ब्लूटूथ", "ப்ளூடூத்", "బ్లూటూత్")
    fun select(nodes: List<IndexedNode>): IndexedNode? {
        val byId = nodes.associateBy { it.id }
        return nodes.filter { node ->
            if (!node.visible || !node.enabled || !node.checkable) return@filter false
            val labels = node.labels.toMutableList()
            var parent = byId[node.parentId]
            repeat(2) { parent?.let { labels += it.labels; parent = byId[it.parentId] } }
            labels.any { label -> bluetooth.any { label.contains(it, ignoreCase = true) } }
        }.singleOrNull()
    }
}

internal class UniversalWifiTask(
    private val context: Context, private val access: OllieAccessibilityService,
    private val current: () -> Boolean,
    private val beforeAction: suspend (android.graphics.Rect, String) -> Boolean = { _, _ -> true },
    private val stage: (String) -> Unit,
) {
    private fun state(): Boolean? = runCatching {
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
    }.getOrNull()

    suspend fun run(desired: Boolean): Boolean {
        if (!current()) return false
        if (state() == desired) return true
        val intent = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) return false
        val settingsPackage = intent.resolveActivity(context.packageManager)?.packageName ?: return false
        val active = access.snapshotActiveWindow()
        val ui = ScreenIndex.context(active)
        if (!access.mayAct() || ui.chooser) return false
        if (!ui.matchesLaunch(settingsPackage) || WifiSelection.select(ScreenIndex.indexed(active)) == null) {
            stage("Opening Wi-Fi settings…")
            if (!runCatching { context.startActivity(intent); true }.getOrDefault(false)) return false
        }
        var target: IndexedNode? = null
        val ready = access.awaitScreen(10000) {
            if (!current()) return@awaitScreen false
            val snapshot = access.snapshotActiveWindow()
            if (snapshot.optString("package") == settingsPackage)
                target = WifiSelection.select(ScreenIndex.indexed(snapshot))
            target != null || state() == desired
        }
        if (!ready || !current()) return false
        if (state() == desired) return true
        val node = target ?: return false
        if (!WifiSelection.shouldToggle(desired, state(), node.checked)) return false
        val initial = access.liveTarget(node.id) ?: return false
        val bounds = android.graphics.Rect().also(initial::getBoundsInScreen)
        if (bounds.isEmpty || !beforeAction(bounds, "Toggling Wi-Fi") || !current()) return false
        val live = access.liveTarget(node.id) ?: return false
        if (!live.isCheckable || live.isChecked != node.checked || !current()) return false
        stage("Acting…")
        if (!access.clickTarget(live)) return false
        stage("Waiting…")
        return access.awaitScreen(10000) {
            if (!current()) return@awaitScreen false
            val fresh = access.snapshotActiveWindow()
            if (fresh.optString("package") != settingsPackage) return@awaitScreen false
            val checked = WifiSelection.select(ScreenIndex.indexed(fresh))?.checked
            NodeMatching.verifiedToggle(desired, checked, state())
        }
    }
}

/** Uses the native Bluetooth Settings switch and verifies the visible checked state afterward. */
internal class UniversalBluetoothTask(
    private val context: Context,
    private val access: OllieAccessibilityService,
    private val current: () -> Boolean,
    private val beforeAction: suspend (android.graphics.Rect, String) -> Boolean = { _, _ -> true },
    private val stage: (String) -> Unit,
) {
    suspend fun run(desired: Boolean): Boolean {
        if (!current()) return false
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val settingsPackage = intent.resolveActivity(context.packageManager)?.packageName ?: return false
        val active = access.snapshotActiveWindow()
        val ui = ScreenIndex.context(active)
        if (!access.mayAct() || ui.chooser) return false
        if (!ui.matchesLaunch(settingsPackage) || BluetoothSelection.select(ScreenIndex.indexed(active)) == null) {
            stage("Opening Bluetooth settings…")
            if (!runCatching { context.startActivity(intent); true }.getOrDefault(false)) return false
        }
        var target: IndexedNode? = null
        val ready = access.awaitScreen(10000) {
            if (!current()) return@awaitScreen false
            val snapshot = access.snapshotActiveWindow()
            if (snapshot.optString("package") == settingsPackage) target = BluetoothSelection.select(ScreenIndex.indexed(snapshot))
            target != null
        }
        if (!ready || !current()) return false
        val node = target ?: return false
        if (node.checked == desired) return true
        val live = access.liveTarget(node.id) ?: return false
        if (!live.isCheckable || live.isChecked != node.checked || !current()) return false
        val bounds = android.graphics.Rect().also(live::getBoundsInScreen)
        if (bounds.isEmpty || !beforeAction(bounds, "Toggling Bluetooth") || !current()) return false
        val refreshed = access.liveTarget(node.id) ?: return false
        if (!refreshed.isCheckable || refreshed.isChecked != node.checked || !current()) return false
        stage("Acting…")
        if (!access.clickTarget(refreshed)) return false
        stage("Verifying Bluetooth…")
        return access.awaitScreen(10000) {
            if (!current()) return@awaitScreen false
            val snapshot = access.snapshotActiveWindow()
            snapshot.optString("package") == settingsPackage &&
                BluetoothSelection.select(ScreenIndex.indexed(snapshot))?.checked == desired
        }
    }
}
