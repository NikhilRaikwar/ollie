package ai.ollie.app

import android.content.Context
import android.content.Intent
import android.provider.Settings

internal enum class SettingsPage { BLUETOOTH, DISPLAY, SOUND }

internal object PlatformSettings {
    fun page(text: String): SettingsPage? {
        val clean = text.trim().lowercase().trimEnd('.', '!', '?')
        val category = when {
            Regex("""\bbluetooth\b|ब्लूटूथ""").containsMatchIn(clean) -> SettingsPage.BLUETOOTH
            Regex("""\bdisplay\b|डिस्प्ले""").containsMatchIn(clean) -> SettingsPage.DISPLAY
            Regex("""\bsound\b|साउंड""").containsMatchIn(clean) -> SettingsPage.SOUND
            else -> return null
        }
        val openPage = Regex("""(?i)^(?:open\s+|show\s+)?(?:bluetooth|display|sound|ब्लूटूथ|डिस्प्ले|साउंड)\s+(?:settings|setting)(?:\s+(?:kholo|khol do|खोलो))?$|^settings\s+(?:me|mein)\s+(?:bluetooth|display|sound)\s+(?:kholo|khol do)$""")
        return category.takeIf { openPage.matches(clean) }
    }

    fun action(page: SettingsPage): String = when (page) {
        SettingsPage.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
        SettingsPage.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
        SettingsPage.SOUND -> Settings.ACTION_SOUND_SETTINGS
    }

    suspend fun open(context: Context, access: OllieAccessibilityService, page: SettingsPage, current: () -> Boolean): Boolean {
        val intent = Intent(action(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pkg = intent.resolveActivity(context.packageManager)?.packageName ?: return false
        val before = ScreenIndex.signature(access.snapshotActiveWindow())
        if (!current() || !runCatching { context.startActivity(intent); true }.getOrDefault(false)) return false
        return access.awaitScreen(10000) {
            if (!current()) return@awaitScreen false
            val snapshot = access.snapshotActiveWindow()
            snapshot.optString("package") == pkg && ScreenIndex.signature(snapshot) != before
        }
    }
}
