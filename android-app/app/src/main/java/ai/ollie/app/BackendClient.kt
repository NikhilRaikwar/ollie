package ai.ollie.app

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.Executors

object BackendClient {
    private val executor = Executors.newCachedThreadPool()
    private val mainThread = Handler(Looper.getMainLooper())
    private val utf8 = StandardCharsets.UTF_8

    fun health(baseUrl: String, callback: (Result<JSONObject>) -> Unit) = async(callback) {
        requestJson("GET", "$baseUrl/health")
    }

    fun plan(
        baseUrl: String,
        goal: String,
        languageCode: String,
        currentPackage: String?,
        uiNodes: JSONArray,
        stepHistory: JSONArray,
        languageStyle: String = "natural",
        callback: (Result<JSONObject>) -> Unit,
    ) = async(callback) {
        postJson(
            "$baseUrl/api/plan",
            JSONObject()
                .put("goal", goal)
                .put("language_code", languageCode)
                .put("language_style", languageStyle)
                .put("current_package", currentPackage)
                .put("ui_nodes", uiNodes)
                .put("step_history", stepHistory),
        )
    }

    fun voiceStep(
        baseUrl: String,
        audio: ByteArray,
        languageCode: String,
        currentPackage: String?,
        uiNodes: JSONArray,
        stepHistory: JSONArray,
        callback: (Result<JSONObject>) -> Unit,
    ) = async(callback) {
        multipart(
            "$baseUrl/api/voice-step",
            fields = mapOf(
                "language_code" to languageCode,
                "current_package" to currentPackage.orEmpty(),
                "ui_nodes" to uiNodes.toString(),
                "step_history" to stepHistory.toString(),
            ),
            fileName = "ollie-command.m4a",
            mimeType = "audio/mp4",
            bytes = audio,
        )
    }

    fun document(
        baseUrl: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        languageCode: String,
        callback: (Result<JSONObject>) -> Unit,
    ) = async(callback) {
        multipart(
            "$baseUrl/api/doc",
            fields = mapOf("language_code" to languageCode),
            fileName = fileName,
            mimeType = mimeType,
            bytes = bytes,
        )
    }

    fun synthesize(baseUrl: String, text: String, languageCode: String, callback: (Result<ByteArray>) -> Unit) = async(callback) {
        val connection = open("$baseUrl/api/tts", "POST").apply {
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            doOutput = true
        }
        connection.outputStream.use {
            it.write(JSONObject().put("text", text).put("language_code", languageCode).toString().toByteArray(utf8))
        }
        readBytes(connection)
    }

    private fun postJson(url: String, body: JSONObject): JSONObject {
        val connection = open(url, "POST").apply {
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            doOutput = true
        }
        connection.outputStream.use { it.write(body.toString().toByteArray(utf8)) }
        return readJson(connection)
    }

    private fun requestJson(method: String, url: String): JSONObject {
        val connection = open(url, method)
        return readJson(connection)
    }

    private fun multipart(
        url: String,
        fields: Map<String, String>,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): JSONObject {
        val boundary = "Ollie${UUID.randomUUID()}"
        val connection = open(url, "POST").apply {
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
        }
        connection.outputStream.use { output ->
            fun text(value: String) = output.write(value.toByteArray(utf8))
            fields.forEach { (name, value) ->
                text("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
            }
            val safeName = fileName.replace("\"", "")
            text("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$safeName\"\r\nContent-Type: $mimeType\r\n\r\n")
            output.write(bytes)
            text("\r\n--$boundary--\r\n")
        }
        return readJson(connection)
    }

    private fun open(url: String, method: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 10_000
        readTimeout = 180_000
        useCaches = false
    }

    private fun readJson(connection: HttpURLConnection): JSONObject {
        val bytes = readBytes(connection)
        return JSONObject(bytes.toString(utf8))
    }

    private fun readBytes(connection: HttpURLConnection): ByteArray {
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val output = ByteArrayOutputStream()
            stream?.use { input -> input.copyTo(output) }
            check(status in 200..299) { "Ollie backend returned HTTP $status" }
            return output.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private fun <T> async(callback: (Result<T>) -> Unit, work: () -> T) {
        executor.execute {
            val result = runCatching(work)
            mainThread.post { callback(result) }
        }
    }
}
