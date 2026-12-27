package ai.ollie.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Plays 24 kHz mono PCM as chunks arrive from the Ollie backend. */
internal class VoicePlayback(
    private val baseUrl: String,
    private val text: String,
    private val language: String,
    private val onStarted: () -> Unit,
    private val onFinished: (Boolean) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val stopped = AtomicBoolean(false)
    @Volatile private var call: Call? = null
    @Volatile private var track: AudioTrack? = null

    fun start() {
        Thread({
            var played = false
            try {
                val body = JSONObject().put("text", text).put("language_code", language)
                    .toString().toRequestBody("application/json".toMediaType())
                val request = Request.Builder().url("$baseUrl/api/tts-stream").post(body).build()
                val active = http.newCall(request)
                call = active
                if (stopped.get()) { active.cancel(); return@Thread }
                active.execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val input = response.body?.byteStream() ?: return@use
                    val min = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    if (min <= 0) return@use
                    val output = AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(AudioFormat.Builder().setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                        .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(min, 8192)).build()
                    track = output
                    val buffer = ByteArray(4096)
                    var carry = 0
                    var frames = 0
                    while (!stopped.get()) {
                        val count = input.read(buffer, carry, buffer.size - carry)
                        if (count < 0) break
                        val size = count + carry
                        val even = size - size % 2
                        if (even > 0) {
                            if (!played) {
                                output.play()
                                played = true
                                main.post { if (!stopped.get()) onStarted() }
                            }
                            val written = output.write(buffer, 0, even, AudioTrack.WRITE_BLOCKING)
                            if (written != even) break
                            frames += written / 2
                        }
                        carry = size - even
                        if (carry != 0) buffer[0] = buffer[even]
                    }
                    if (played && !stopped.get()) {
                        // Let the final buffered audio drain before releasing the track.
                        val deadline = android.os.SystemClock.elapsedRealtime() + 1500
                        while (!stopped.get() && output.playbackHeadPosition < frames &&
                            android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(10)
                        output.stop()
                    }
                }
            } catch (_: Exception) {
                // The caller may use the non-streaming speech path if playback never began.
            } finally {
                runCatching { track?.release() }; track = null; call = null
                if (!stopped.get()) main.post { if (!stopped.get()) onFinished(played) }
            }
        }, "ollie-speech").start()
    }

    fun stop() {
        stopped.set(true)
        call?.cancel()
        runCatching { track?.pause(); track?.flush() }
    }

    companion object {
        private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS).build()
    }
}
