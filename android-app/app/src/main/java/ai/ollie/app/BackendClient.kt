package ai.ollie.app

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

object BackendClient {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainThread = Handler(Looper.getMainLooper())

    fun planNextAction(
        spokenGoal: String,
        accessibilityTree: JSONObject,
        languageCode: String = "hi-IN",
        callback: (Result<JSONObject>) -> Unit,
    ) {
        executor.execute {
            val result = runCatching {
                val base = BuildConfig.BACKEND_BASE_URL.trimEnd('/')
                val connection = (URL("$base/api/plan").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 8_000
                    readTimeout = 45_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                val body = JSONObject()
                    .put("spoken_goal", spokenGoal)
                    .put("language_code", languageCode)
                    .put("accessibility_tree", accessibilityTree)
                    .toString()
                connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                connection.disconnect()
                check(status in 200..299) { "Ollie backend returned HTTP $status" }
                JSONObject(response)
            }
            mainThread.post { callback(result) }
        }
    }
}
