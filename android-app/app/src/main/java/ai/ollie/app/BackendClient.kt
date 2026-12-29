package ai.ollie.app

import android.os.Handler
import android.os.Looper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object BackendClient {
    private val calls = java.util.concurrent.ConcurrentHashMap.newKeySet<okhttp3.Call>()
    private val epochs = RequestEpoch()
    fun cancelAll() { epochs.stop(); calls.forEach { it.cancel() }; calls.clear() }
    private val executor = Executors.newCachedThreadPool()
    private val mainThread = Handler(Looper.getMainLooper())
    private val utf8 = StandardCharsets.UTF_8
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun health(baseUrl: String, callback: (Result<JSONObject>) -> Unit) = async(callback) {
        requestJson("GET", "$baseUrl/health")
    }

    fun feedback(baseUrl: String, message: String, id: String, callback: (Result<JSONObject>) -> Unit) =
        async(callback, retry = false, scoped = false) {
            postJson("$baseUrl/api/feedback", JSONObject().put("message", message).put("submission_id", id))
        }

    fun goal(baseUrl: String, goal: String, language: String, style: String, generation: Long,
             turns: JSONArray, requestedApp: String? = null, intentHint: String? = null,
             callback: (Result<JSONObject>) -> Unit) = async(callback) {
        postJson("$baseUrl/api/agent-goal", JSONObject().put("goal", goal).put("language_code", language)
            .put("language_style", style).put("generation_id", generation)
            .put("turns", turns).put("requested_app", requestedApp).put("intent_hint", intentHint))
    }

    fun plan(
        baseUrl: String,
        goal: String,
        languageCode: String,
        currentPackage: String?,
        snapshot: JSONObject,
        stepHistory: JSONArray,
        languageStyle: String = "natural",
        goalState: JSONObject? = null,
        generation: Long = 0,
        guideMode: Boolean,
        callback: (Result<JSONObject>) -> Unit,
    ) = async(callback) {
        val state = goalState ?: JSONObject()
        val projected = PlannerScreen.project(snapshot, goal, state, stepHistory)
        check(!Shield.active && !ScreenPolicy.banking(currentPackage.orEmpty()))
        val result = postJson(
            "$baseUrl/api/agent-step",
            JSONObject()
                .put("goal", goal)
                .put("language_code", languageCode)
                .put("language_style", languageStyle)
                .put("current_package", currentPackage)
                .put("ui_nodes", projected)
                .put("step_history", stepHistory)
                .put("goal_state", state).put("generation_id", generation).put("guide_mode", guideMode),
        )
        // Older servers omit answer_only. Never infer action success from their "done".
        if (!result.has("answer_only") && result.optString("action") == "done" &&
            !guideMode && stepHistory.length() == 0 && Outcome.question(goal)) {
            result.put("answer_only", true)
        }
        result
    }

    fun transcribe(baseUrl: String, wav: ByteArray, callback: (Result<JSONObject>) -> Unit) = async(callback) {
        multipart("$baseUrl/api/stt", mapOf("mode" to "codemix", "language_code" to "unknown"),
            "ollie-command.wav", "audio/wav", wav)
    }
    fun document(
        baseUrl: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        languageCode: String,
        focus: String,
        callback: (Result<JSONObject>) -> Unit,
    ) = async(callback, retry = false, scoped = false) {
        multipart(
            "$baseUrl/api/doc",
            fields = mapOf("language_code" to languageCode, "focus" to focus),
            fileName = fileName,
            mimeType = mimeType,
            bytes = bytes,
        )
    }

    fun synthesize(baseUrl: String, text: String, languageCode: String, callback: (Result<ByteArray>) -> Unit) = async(callback) {
        val body = JSONObject().put("text", text).put("language_code", languageCode)
            .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url("$baseUrl/api/tts").post(body).build()
        execute(request)
    }

    private fun postJson(url: String, body: JSONObject): JSONObject {
        val requestBody = body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        return requestJson("POST", url, requestBody)
    }

    private fun requestJson(method: String, url: String, body: okhttp3.RequestBody? = null): JSONObject {
        val builder = Request.Builder().url(url)
        if (method == "POST") builder.post(body ?: ByteArray(0).toRequestBody(null)) else builder.get()
        return JSONObject(execute(builder.build()).toString(utf8))
    }

    private fun multipart(
        url: String,
        fields: Map<String, String>,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): JSONObject {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .apply {
                fields.forEach { (name, value) -> addFormDataPart(name, value) }
                addFormDataPart("file", fileName, bytes.toRequestBody(mimeType.toMediaType()))
            }
            .build()
        return JSONObject(execute(Request.Builder().url(url).post(body).build()).toString(utf8))
    }

    private fun execute(request: Request): ByteArray {
        val document = request.url.encodedPath == "/api/doc"
        val client = if (document) http.newBuilder().readTimeout(220, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS).build() else http
        val call = client.newCall(request)
        // Voice Stop must not cancel a form the user is submitting separately.
        if (!document && request.url.encodedPath != "/api/feedback") calls.add(call)
        try {
            val start = android.os.SystemClock.elapsedRealtime()
            return call.execute().use { response ->
                if (request.url.encodedPath in setOf("/api/agent-goal", "/api/agent-step"))
                    Latency.log("planning", start)
                val bytes = response.body?.bytes() ?: ByteArray(0)
                if (!response.isSuccessful) {
                    val detail = runCatching { JSONObject(bytes.toString(utf8)).optString("detail") }.getOrDefault("")
                    throw BackendHttpException(response.code, detail.take(240))
                }
                bytes
            }
        } finally { calls.remove(call) }
    }
    internal class BackendHttpException(val status: Int, val detail: String) : IOException("Backend returned HTTP $status: $detail")

    private fun <T> async(
        callback: (Result<T>) -> Unit,
        onRetry: () -> Unit = {},
        retry: Boolean = true,
        scoped: Boolean = true,
        work: () -> T,
    ) {
        val turn = epochs.current()
        fun allowed() = !scoped || epochs.accepts(turn)
        executor.execute {
            if (!allowed()) return@execute
            val result = runCatching {
                try {
                    work()
                } catch (error: Exception) {
                    val shouldRetry = error is SocketTimeoutException || (error is BackendHttpException && error.status in setOf(502, 503))
                    if (!retry || !shouldRetry) throw error
                    onRetry()
                    Thread.sleep(250)
                    if (!allowed()) return@execute
                    work()
                }
            }
            mainThread.post { if (allowed()) callback(result) }
        }
    }
}
