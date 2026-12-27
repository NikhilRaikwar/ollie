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
        val normalized = name.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")
        if (normalized.isEmpty()) return null
        return apps.filter { it.label.lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ") == normalized }
            .singleOrNull()?.packageName
    }

    fun mentioned(text: String): List<InstalledApp> {
        val clean = EmailAddress.withoutAddresses(text)
        return launchers().filter { app -> UniversalCommands.appMention(clean, listOf(app.label)) != null }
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
