package ai.ollie.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/** User-started PCM session. Batch is an explicit fallback if streaming is unavailable. */
internal class VoiceCapture(
    private val context: Context,
    private val baseUrl: String,
    private val generation: Long,
    private val listener: Listener,
    private val followUp: Boolean = false,
    private val allowed: () -> Boolean = { true },
) {
    interface Listener {
        fun speechStarted()
        fun partial(text: String)
        fun final(text: String, language: String)
        fun fallback(wav: ByteArray)
        fun unavailable()
        fun streamStatus(ready: Boolean) {}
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
    @Volatile private var quietMs = 0
    private var voiceRevision = 0L
    @Volatile private var hadFinal = false
    // Accessed only on the main looper. Keep PCM intact until a complete turn is delivered.
    private var prefix = ""
    private var delayedFinal: Runnable? = null

    private fun moreSpeech() {
        delayedFinal?.let(main::removeCallbacks)
        delayedFinal = null
    }

    private fun acceptSegment(text: String, language: String) {
        if (!running.get()) return
        moreSpeech()
        if (text.isBlank()) { emitFallback(); return }
        if (!allowed()) { stop(); listener.unavailable(); return }
        if (followUp && !synchronized(lock) { heardSpeech }) {
            stop()
            listener.unavailable()
            return
        }
        val previous = prefix
        val joined = VoiceShortcuts.join(previous, text)
        prefix = joined
        val (silence, revision) = synchronized(lock) { quietMs to voiceRevision }
        val delay = TurnTiming.waitFor(joined, silence)
        if (delay == 0L || finishing.get()) { listener.final(joined, language); return }
        listener.partial(joined)
        val commit = Runnable {
            if (!running.get()) return@Runnable
            if (!allowed()) { stop(); listener.unavailable(); return@Runnable }
            // New speech invalidates the tentative end. A missing final falls back to the entire PCM turn.
            if (synchronized(lock) { heardSpeech && (quietMs < 300 || voiceRevision != revision) }) return@Runnable
            listener.final(joined, language)
        }
        delayedFinal = commit
        main.postDelayed(commit, delay)
    }
    private var echo: AcousticEchoCanceler? = null
    private var suppression: NoiseSuppressor? = null
    private val activity = SpeechActivity()

    fun start(): Boolean {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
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
        suppression = runCatching {
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(audio.audioSessionId)?.apply { enabled = true }
            else null
        }.getOrNull()
        if (!runCatching { audio.startRecording(); true }.getOrDefault(false)) { releaseAudio(); return false }
        running.set(true)
        streaming = true
        // A silent follow-up stays on device and consumes no upstream session.
        if (!followUp) connect()
        Thread({ readAudio() }, "ollie-voice").start()
        return true
    }

    private fun connect() {
        if (!running.get() || !allowed()) return
        val wsUrl = baseUrl.trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/ws/voice"
        socket = http.newWebSocket(Request.Builder().url(wsUrl).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!running.get() || !streaming) { webSocket.cancel(); return }
                webSocket.send(JSONObject().put("type", "start").put("generation_id", generation).toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!running.get() || !streaming) return
                val event = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (event.optString("type")) {
                    "ready" -> {
                        synchronized(lock) {
                            // Send buffered audio in small frames, in order, before live frames.
                            val buffered = pcm.toByteArray()
                            var offset = 0
                            while (offset < buffered.size) {
                                val end = minOf(offset + 3200, buffered.size)
                                if (!webSocket.send(buffered.copyOfRange(offset, end).toByteString())) { streaming = false; break }
                                offset = end
                            }
                            connected = streaming
                        }
                        main.post { if (running.get()) listener.streamStatus(connected) }
                    }
                    "speech_start" -> main.post {
                        if (running.get()) { moreSpeech(); listener.speechStarted() }
                    }
                    "partial" -> main.post {
                        if (running.get()) {
                            moreSpeech()
                            listener.partial(VoiceShortcuts.join(prefix, event.optString("text")))
                        }
                    }
                    "final" -> {
                        hadFinal = true
                        main.post { acceptSegment(event.optString("text"), event.optString("language", "unknown")) }
                    }
                    "error" -> useFallbackStream(webSocket)
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                useFallbackStream(webSocket)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                useFallbackStream(webSocket)
            }
        })
        main.postDelayed({
            if (running.get() && !connected && streaming) {
                streaming = false
                socket?.cancel()
                listener.streamStatus(false)
            }
        }, 8000)
    }

    private fun useFallbackStream(webSocket: WebSocket) {
        if (!running.get() || !streaming) return
        streaming = false
        connected = false
        webSocket.cancel()
        main.post { if (running.get()) listener.streamStatus(false) }
        if (finishing.get()) emitFallback()
    }

    private fun readAudio() {
        val frame = ShortArray(640)
        val startedAt = SystemClock.elapsedRealtime()
        try {
            while (running.get() && !finishing.get()) {
                val count = recorder?.read(frame, 0, frame.size, AudioRecord.READ_BLOCKING) ?: break
                if (count <= 0 || !allowed()) {
                    if (running.get() && !finishing.get()) main.post { if (running.get()) listener.unavailable() }
                    break
                }
                val bytes = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                var energy = 0.0
                for (i in 0 until count) { bytes.putShort(frame[i]); energy += frame[i].toDouble() * frame[i] }
                val data = bytes.array()
                var localStart = false
                var localEnd = false
                synchronized(lock) {
                    val rms = sqrt(energy / count)
                    val voiced = if (followUp) activity.voiced(rms, count * 1000 / 16000) else rms > 450
                    // Keep a short pre-roll without filling the fallback buffer during silence.
                    if (!heardSpeech && !voiced && pcm.size() >= 16000) pcm.reset()
                    if (pcm.size() < 16000 * 2 * 20) pcm.write(data)
                    if (streaming && connected && socket?.send(data.toByteString()) != true) {
                        streaming = false
                        connected = false
                        main.post { listener.streamStatus(false) }
                    }
                    if (voiced) {
                        voiceRevision++
                        if (!heardSpeech) { heardSpeech = true; localStart = true }
                        quietMs = 0
                    } else if (heardSpeech) quietMs += count * 1000 / 16000
                    if (heardSpeech && (quietMs >= TurnTiming.silence || pcm.size() >= 16000 * 2 * 20)) localEnd = true
                }
                if (localStart) main.post {
                    if (running.get() && allowed()) {
                        listener.speechStarted()
                        if (followUp) connect()
                    }
                }
                if (streaming && ((localEnd && quietMs >= TurnTiming.silence + 160) || SystemClock.elapsedRealtime() - startedAt > 22000)) { finish(); break }
                if (!streaming) {
                    if (localEnd) { emitFallback(); break }
                }
                if (!hadFinal && !heardSpeech && TurnTiming.expired(followUp, SystemClock.elapsedRealtime() - startedAt)) {
                    if (running.compareAndSet(true, false)) main.post { listener.unavailable() }
                    socket?.cancel()
                    break
                }
            }
        } catch (_: RuntimeException) {
            main.post { if (running.get() && !finishing.get()) listener.unavailable() }
        } finally { releaseAudio() }
    }

    fun waitingForSpeech() = synchronized(lock) { !heardSpeech && !hadFinal && !finishing.get() }

    fun finish() {
        if (!running.get() || !finishing.compareAndSet(false, true)) return
        runCatching { recorder?.stop() }
        if (streaming && connected) {
            socket?.send(JSONObject().put("type", "finish").toString())
            main.postDelayed({ if (running.get()) emitFallback() }, 5000)
        } else emitFallback()
    }

    private fun emitFallback() {
        if (!running.compareAndSet(true, false)) return
        val data = synchronized(lock) { if (heardSpeech && allowed()) pcm.toByteArray() else ByteArray(0) }
        socket?.cancel()
        runCatching { recorder?.stop() }
        if (data.isEmpty()) main.post { listener.unavailable() }
        else main.post { listener.fallback(wav(data)) }
    }

    fun stop() {
        moreSpeech()
        running.set(false)
        socket?.close(1000, "finished")
        socket = null
        runCatching { recorder?.stop() }
    }

    private fun releaseAudio() {
        runCatching { suppression?.release() }; suppression = null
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
