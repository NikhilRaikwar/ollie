package ai.ollie.app

import android.content.Context
import android.content.Intent
import android.provider.Settings

internal enum class SettingsPage { WIFI, BLUETOOTH, DISPLAY, SOUND }

internal object PlatformSettings {
    fun page(text: String): SettingsPage? {
        val clean = UniversalCommands.normalizeNoisy(text)
        val category = when {
            listOf("wifi", "wi-fi", "wi fi", "वाईफाई", "वाई-फाई", "வைஃபை", "விவைபை", "వైఫై").any { clean.contains(it) } -> SettingsPage.WIFI
            listOf("bluetooth", "ब्लूटूथ", "ப்ளூடூத்", "బ్లూటూత్").any { clean.contains(it) } -> SettingsPage.BLUETOOTH
            listOf("display", "डिस्प्ले").any { clean.contains(it) } -> SettingsPage.DISPLAY
            listOf("sound", "साउंड").any { clean.contains(it) } -> SettingsPage.SOUND
            else -> return null
        }
        val openPage = Regex("(?i)\\b(?:settings?|setting|open|show|kholo|khol|jao|mein|me)\\b|खोलो|सेटिंग|அமைப்ப|திற|సెట్టింగ్స్|తెరువు")
        return category.takeIf { openPage.containsMatchIn(clean) }
    }

    fun action(page: SettingsPage): String = when (page) {
        SettingsPage.WIFI -> Settings.ACTION_WIFI_SETTINGS
        SettingsPage.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
        SettingsPage.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
        SettingsPage.SOUND -> Settings.ACTION_SOUND_SETTINGS
    }

    suspend fun open(context: Context, access: OllieAccessibilityService, page: SettingsPage, current: () -> Boolean): Boolean {
        val intent = Intent(action(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pkg = intent.resolveActivity(context.packageManager)?.packageName ?: return false
        val snapshotBefore = access.snapshotActiveWindow()
        val ui = ScreenIndex.context(snapshotBefore)
        if (!current() || ui.chooser) return false
        if (ui.matchesLaunch(pkg) && (snapshotBefore.optString("activity").contains(page.name + "Settings", true) ||
                ui.title.equals(page.name, true) ||
                (page == SettingsPage.WIFI && ui.title.equals("Wi-Fi", true)))) return true
        val before = ScreenIndex.signature(snapshotBefore)
        if (!current() || !access.mayAct() || !runCatching { context.startActivity(intent); true }.getOrDefault(false)) return false
        return access.awaitScreen(10000) {
            if (!current()) return@awaitScreen false
            val snapshot = access.snapshotActiveWindow()
            snapshot.optString("package") == pkg && ScreenIndex.signature(snapshot) != before
        }
    }
}
