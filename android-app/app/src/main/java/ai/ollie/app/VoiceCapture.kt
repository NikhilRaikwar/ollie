package ai.ollie.app

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/** A user-started voice session. PCM is retained briefly for the REST fallback. */
internal class VoiceCapture(
    private val baseUrl: String,
    private val generation: Long,
    private val listener: Listener,
) {
    interface Listener {
        fun speechStarted()
        fun partial(text: String)
        fun final(text: String, language: String)
        fun fallback(wav: ByteArray)
        fun unavailable()
    }

    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val finishing = AtomicBoolean(false)
    @Volatile private var streaming = false
    @Volatile private var connected = false
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var socket: WebSocket? = null
    private val lock = Any()
    private val pcm = ByteArrayOutputStream()
    private var heardSpeech = false
    private var quietMs = 0
    private var gotFinal = false
    private var echo: AcousticEchoCanceler? = null

    fun start(): Boolean {
        val minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return false
        val audio = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum * 2, 4096))
        }.getOrNull() ?: return false
        if (audio.state != AudioRecord.STATE_INITIALIZED) { audio.release(); return false }
        recorder = audio
        if (AcousticEchoCanceler.isAvailable()) {
            echo = runCatching { AcousticEchoCanceler.create(audio.audioSessionId)?.apply { enabled = true } }.getOrNull()
        }
        val started = runCatching { audio.startRecording(); true }.getOrDefault(false)
        if (!started) { releaseAudio(); return false }
        running.set(true)
        streaming = true
        val wsUrl = baseUrl.trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/ws/voice"
        val request = Request.Builder().url(wsUrl).build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                synchronized(lock) {
                    webSocket.send(JSONObject().put("type", "start").put("generation_id", generation).toString())
                    if (pcm.size() > 0) webSocket.send(pcm.toByteArray().toByteString())
                    connected = true
                }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (event.optString("type")) {
                    "speech_start" -> main.post { listener.speechStarted() }
                    "partial" -> main.post { listener.partial(event.optString("text")) }
                    "final" -> {
                        synchronized(lock) { pcm.reset(); heardSpeech = false; quietMs = 0; gotFinal = true }
                        main.post { listener.final(event.optString("text"), event.optString("language", "unknown")) }
                        if (finishing.get()) stop()
                    }
                    "error" -> { streaming = false; webSocket.close(1000, "fallback") }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                streaming = false
                if (finishing.get() && running.get()) emitFallback()
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                streaming = false
                if (finishing.get() && running.get()) emitFallback()
            }
        })
        main.postDelayed({
            if (running.get() && !connected) { streaming = false; socket?.cancel() }
        }, 1800)
        Thread({ readAudio() }, "ollie-voice").start()
        return true
    }

    private fun readAudio() {
        val frame = ShortArray(640)
        val startedAt = SystemClock.elapsedRealtime()
        try {
            while (running.get() && !finishing.get()) {
                val count = recorder?.read(frame, 0, frame.size, AudioRecord.READ_BLOCKING) ?: break
                if (count <= 0) break
                val bytes = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                var energy = 0.0
                for (i in 0 until count) { bytes.putShort(frame[i]); energy += frame[i].toDouble() * frame[i] }
                val data = bytes.array()
                var localStart = false
                var localEnd = false
                synchronized(lock) {
                    if (gotFinal && !heardSpeech && pcm.size() > 32000) pcm.reset()
                    if (pcm.size() < 16000 * 2 * 20) pcm.write(data)
                    if (streaming && connected && socket?.send(data.toByteString()) != true) streaming = false
                    val voiced = sqrt(energy / count) > 450
                    if (voiced) {
                        if (!heardSpeech) { heardSpeech = true; localStart = true }
                        quietMs = 0
                    } else if (heardSpeech) quietMs += count * 1000 / 16000
                    if (heardSpeech && (quietMs >= 800 || pcm.size() >= 16000 * 2 * 20)) localEnd = true
                }
                if (streaming) {
                    // The opening control frame must precede all audio. Wait for connection.
                } else {
                    if (localStart) main.post { listener.speechStarted() }
                    if (localEnd) emitFallback()
                }
                if (!gotFinal && !heardSpeech && SystemClock.elapsedRealtime() - startedAt > 6000) {
                    main.post { listener.unavailable() }; break
                }
            }
        } finally { releaseAudio() }
    }

    fun finish() {
        if (!running.get() || !finishing.compareAndSet(false, true)) return
        runCatching { recorder?.stop() }
        if (streaming && connected) {
            socket?.send(JSONObject().put("type", "finish").toString())
            main.postDelayed({ if (running.get()) emitFallback() }, 3000)
        } else emitFallback()
    }

    private fun emitFallback() {
        if (!running.compareAndSet(true, false)) return
        val data = synchronized(lock) { pcm.toByteArray() }
        socket?.cancel()
        runCatching { recorder?.stop() }
        if (data.isEmpty()) main.post { listener.unavailable() }
        else main.post { listener.fallback(wav(data)) }
    }

    fun stop() {
        running.set(false)
        socket?.close(1000, "finished")
        socket = null
        runCatching { recorder?.stop() }
    }

    private fun releaseAudio() {
        runCatching { echo?.release() }; echo = null
        runCatching { recorder?.release() }; recorder = null
    }

    companion object {
        private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS).build()

        internal fun wav(pcm: ByteArray): ByteArray {
            val out = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
            out.put("RIFF".toByteArray()); out.putInt(36 + pcm.size); out.put("WAVEfmt ".toByteArray())
            out.putInt(16); out.putShort(1); out.putShort(1); out.putInt(16000); out.putInt(32000)
            out.putShort(2); out.putShort(16); out.put("data".toByteArray()); out.putInt(pcm.size); out.put(pcm)
            return out.array()
        }
    }
}
