package ai.ollie.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import java.util.Locale

internal data class InstalledApp(val label: String, val packageName: String)

internal class AppResolution(private val context: Context) {
    private val pm get() = context.packageManager
    fun launchers(): List<InstalledApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0).map {
            InstalledApp(it.loadLabel(pm).toString().trim(), it.activityInfo.packageName)
        }.distinctBy { it.packageName }
    }

    fun resolve(name: String): String? {
        val apps = launchers()
        apps.singleOrNull { it.packageName == name }?.let { return it.packageName }
        if (name.contains('.') && runCatching { pm.getLaunchIntentForPackage(name) != null }.getOrDefault(false)) return name
        val dialerPackage = runCatching {
            pm.resolveActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:")), PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
        }.getOrNull()
        if (name.contains('.') && name == dialerPackage) return name
        val normalized = name.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")
        if (normalized.isEmpty()) return null
        if (normalized in setOf("brave", "brave browser") && apps.any { it.packageName == "com.brave.browser" }) return "com.brave.browser"
        return apps.filter { it.label.lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ") == normalized }
            .singleOrNull()?.packageName
    }

    fun callTarget(channel: CallChannel): InstalledApp? {
        val apps = launchers()
        val dialerPackage = if (channel == CallChannel.PHONE) runCatching {
            pm.resolveActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:")), PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
        }.getOrNull() else null
        val byPackage = when (channel) {
            CallChannel.PHONE -> dialerPackage?.let { packageName -> apps.firstOrNull { it.packageName == packageName } }
            CallChannel.WHATSAPP -> apps.firstOrNull { it.packageName.equals("com.whatsapp", true) }
            CallChannel.TELEGRAM -> apps.firstOrNull { it.packageName in setOf("org.telegram.messenger", "org.thunderdog.challegram") }
            CallChannel.INSTAGRAM -> apps.firstOrNull { it.packageName.equals("com.instagram.android", true) }
        }
        if (byPackage != null) return byPackage
        if (channel == CallChannel.PHONE && !dialerPackage.isNullOrBlank()) return InstalledApp("Phone", dialerPackage)

        val aliases = when (channel) {
            CallChannel.PHONE -> listOf("phone", "phone by google", "google phone", "dialer", "phone and contacts", "телефон", "फ़ोन", "फोन")
            CallChannel.WHATSAPP -> listOf("whatsapp", "whats app", "whatsapp business")
            CallChannel.TELEGRAM -> listOf("telegram", "telegram x")
            CallChannel.INSTAGRAM -> listOf("instagram", "insta")
        }
        return apps.firstOrNull { app ->
            val label = app.label.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
            aliases.any { label == it || label.startsWith("$it ") } || when (channel) {
                CallChannel.PHONE -> app.packageName.lowercase(Locale.ROOT).let {
                    it == "com.google.android.dialer" || it == "com.android.dialer" ||
                        it == "com.vivo.dialer" || it == "com.samsung.android.dialer" ||
                        it == "com.oneplus.dialer"
                }
                else -> false
            }
        }
    }

    fun mentioned(text: String): List<InstalledApp> {
        val clean = EmailAddress.withoutAddresses(text)
        return launchers().filter { app -> UniversalCommands.appMention(clean, listOf(app.label)) != null }
    }

    fun browser(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == "null") return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org/")).setPackage(pkg)
        return pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
    }

    fun emailHandlers(): Set<String> = pm.queryIntentActivities(
        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), PackageManager.MATCH_DEFAULT_ONLY
    ).map { it.activityInfo.packageName }.toSet()

    fun defaultEmail(): String? {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        return resolved?.takeIf { it in emailHandlers() } ?: emailHandlers().singleOrNull()
    }
}
