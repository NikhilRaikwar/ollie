package ai.ollie.app

import android.content.SharedPreferences
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal object AppUpdates {
    private const val API = "https://api.github.com/repos/NikhilRaikwar/ollie/releases/latest"
    private const val RELEASES = "https://github.com/NikhilRaikwar/ollie/releases/download/"
    private val http = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build()
    private val version = Regex("""v?(\d+)\.(\d+)\.(\d+)""")

    fun newer(tag: String, installed: String): Boolean {
        val remote = version.matchEntire(tag)?.groupValues ?: return false
        val local = version.matchEntire(installed)?.groupValues ?: return false
        for (i in 1..3) {
            val a = remote[i].toIntOrNull() ?: return false
            val b = local[i].toIntOrNull() ?: return false
            if (a != b) return a > b
        }
        return false
    }

    fun download(tag: String): String {
        require(version.matches(tag))
        return "$RELEASES$tag/ollie.apk"
    }

    suspend fun latest(prefs: SharedPreferences, force: Boolean): String? = withContext(Dispatchers.IO) {
        val last = prefs.getLong("release_checked", 0L)
        val now = System.currentTimeMillis()
        val tag = if (!force && now - last in 0L until TimeUnit.HOURS.toMillis(12)) {
            prefs.getString("release_tag", "").orEmpty()
        } else {
            val request = Request.Builder().url(API).header("Accept", "application/vnd.github+json").build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Release unavailable")
                val data = JSONObject(response.body?.string().orEmpty())
                val name = data.getString("tag_name")
                val assets = data.getJSONArray("assets")
                if (data.optBoolean("draft") || data.optBoolean("prerelease") || !version.matches(name) ||
                    (0 until assets.length()).none { assets.getJSONObject(it).optString("browser_download_url") == download(name) }
                ) throw IOException("No official APK")
                prefs.edit().putLong("release_checked", now).putString("release_tag", name).apply()
                name
            }
        }
        tag.takeIf { newer(it, BuildConfig.VERSION_NAME) }
    }
}
