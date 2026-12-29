package ai.ollie.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telephony.PhoneNumberUtils

/** Numbers stay local. A selected number is never taken from a server action. */
internal class ContactActions(private val context: Context) {
    data class Match(val name: String, val number: String)
    private val prefs = context.getSharedPreferences("ollie_preferences", Context.MODE_PRIVATE)
    private fun enabled(key: String, permission: String) = prefs.getBoolean(key, false) &&
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    fun lookupEnabled() = enabled("contacts", Manifest.permission.READ_CONTACTS)
    fun canCall() = enabled("direct_calls", Manifest.permission.CALL_PHONE) &&
        context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    fun find(name: String): List<Match> {
        if (!lookupEnabled()) return emptyList()
        return ChatMemory.candidates(name).flatMap(::lookup).distinctBy { it.number }.sortedByDescending { it.name.equals(name, true) }
    }

    private fun lookup(name: String): List<Match> {
        val uri = Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(name))
        val found = mutableListOf<Match>()
        context.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use { rows ->
            while (rows.moveToNext() && found.size < 12) {
                val label = rows.getString(0)?.trim() ?: continue
                if (!label.contains(name, ignoreCase = true)) continue
                val raw = rows.getString(1) ?: continue
                if (raw.any { !it.isDigit() && it !in " +()-." }) continue
                val number = PhoneNumberUtils.normalizeNumber(raw)
                if (number.matches(Regex("""\+?[0-9]{7,15}"""))) found += Match(label, number)
            }
        }
        return found.distinctBy { it.number }.sortedByDescending { it.name.equals(name, true) }
    }

    fun dial(person: Match, confirmedCall: Boolean): Boolean {
        if (!lookupEnabled() || (confirmedCall && !canCall())) return false
        val action = if (confirmedCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return launch(Intent(action, Uri.fromParts("tel", person.number, null)))
    }

    fun openChat(person: Match, app: String): Boolean {
        if (!lookupEnabled() || app !in setOf("com.whatsapp", "com.whatsapp.w4b")) return false
        val number = when {
            person.number.startsWith("+") -> person.number.drop(1)
            person.number.matches(Regex("[6-9][0-9]{9}")) -> "91" + person.number
            person.number.matches(Regex("91[6-9][0-9]{9}")) -> person.number
            else -> return false
        }
        val url = Uri.Builder().scheme("https").authority("wa.me").appendPath(number)
            .build()
        return launch(Intent(Intent.ACTION_VIEW, url).setPackage(app))
    }

    private fun launch(intent: Intent) = runCatching {
        if (Shield.active || OllieAccessibilityService.current()?.mayAct() == false) return@runCatching false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
