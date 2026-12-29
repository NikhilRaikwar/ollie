package ai.ollie.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

internal object WakePhrase {
    private val prefix = Regex("(?i)^(?:(?:hey|hi|हे) +)?(?:ollie|olly|olli|ओली|ऑली|ओल्ली|ऑल्ली|ஓலி|ఓలీ|ઓલી|ওলি|ಓಲಿ|ഓലി|ਓਲੀ|ଓଲି)(?:[ ,.!?।]+|$)")
    fun command(text: String): String? {
        val clean = text.trim()
        return prefix.find(clean)?.let { clean.substring(it.range.last + 1).trim() }
    }
}

/** Require a short run of voice energy before an automatic capture can submit a turn. */
internal class SpeechActivity {
    private var consecutiveMs = 0
    private var floor = 180.0
    fun voiced(rms: Double, durationMs: Int): Boolean {
        if (!rms.isFinite()) return false
        val threshold = maxOf(450.0, floor * 2.4)
        if (rms < threshold) floor = (floor * 0.92 + rms * 0.08).coerceIn(100.0, 900.0)
        consecutiveMs = if (rms >= threshold) consecutiveMs + durationMs else 0
        return consecutiveMs >= 120
    }
}

/** Slow down no-speech restarts so the Android mic indicator does not flicker. */
internal object WakeRetry {
    fun delayMs(error: Int, consecutiveErrors: Int): Long? = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH -> 1400L
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 2400L
        else -> if (consecutiveErrors >= 3) null else 1800L * consecutiveErrors.coerceAtLeast(1)
    }
}

/** No partial hypothesis, timeout or recognizer error can open the command microphone. */
internal class WakeGate {
    private var blockedUntil = 0L
    private val explicit = Regex("""(?i)^(?:hey|हे|हेय)[,\s]+""")

    fun accept(raw: String, final: Boolean, confidence: Float?, strict: Boolean, now: Long): String? {
        if (!final || now < blockedUntil) return null
        val phrase = raw.trim()
        val named = explicit.containsMatchIn(phrase)
        if (strict && !named) return null
        if (confidence != null && confidence != -1f &&
            (!confidence.isFinite() || confidence < (if (named) 0.68f else 0.8f))) return null
        val command = WakePhrase.command(phrase.replaceFirst(explicit, "")) ?: return null
        if (WakePhrase.command(command) != null) return null
        blockedUntil = now + 1800
        return command
    }

    companion object {
        fun mayWake(busy: Boolean, playing: Boolean, recording: Boolean, media: Boolean,
                    now: Long, quietUntil: Long) =
            !busy && !playing && !recording && !media && now >= quietUntil

        fun canInterrupt(busy: Boolean, waitingForReview: Boolean, pending: Boolean) =
            busy && !waitingForReview && !pending

        fun followWithoutName(wake: Boolean, follow: Boolean, conversation: Boolean = false) = conversation || (!wake && follow)
    }
}

// Only the installed offline recognizer can listen between requests.
internal class WakeListener(
    private val context: Context,
    private val enabled: () -> Boolean,
    private val allowed: () -> Boolean,
    private val strict: () -> Boolean,
    private val wake: (String) -> Unit,
    private val unavailable: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val gate = WakeGate()
    private var recognizer: SpeechRecognizer? = null
    private var next = 0L
    private val deadline = Runnable { release(cancel = true) }
    private var errors = 0
    private fun release(cancel: Boolean = false) {
        handler.removeCallbacks(deadline)
        AudioController.shared.release(AudioController.Owner.WAKE)
        val old = recognizer
        recognizer = null
        if (cancel) runCatching { old?.cancel() }
        runCatching { old?.destroy() }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        release(cancel = true)
    }

    fun start() {
        stop()
        errors = 0
        if (enabled()) handler.post(poll)
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!enabled()) { stop(); return }
            if (!allowed()) release()
            else if (recognizer == null && SystemClock.elapsedRealtime() >= next) {
                if (!runCatching { listen() }.getOrDefault(false)) { stop(); unavailable(); return }
            }
            handler.postDelayed(this, if (recognizer == null) 1000 else 350)
        }
    }

    private fun listen(): Boolean {
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return false
        if (!AudioController.shared.acquire(AudioController.Owner.WAKE, ::release)) return true
        val engine = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        recognizer = engine
        handler.postDelayed(deadline, 15000)
        engine.setRecognitionListener(object : RecognitionListener {
            fun finish(delay: Long) {
                next = SystemClock.elapsedRealtime() + delay
                release()
            }
            override fun onPartialResults(results: Bundle?) = Unit
            override fun onResults(results: Bundle?) {
                if (recognizer !== engine) return
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                val score = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()
                val command = if (allowed()) gate.accept(text, true, score, strict(), SystemClock.elapsedRealtime()) else null
                errors = 0
                finish(if (command == null) WakeRetry.delayMs(SpeechRecognizer.ERROR_NO_MATCH, 0)!! else 900)
                if (command != null) {
                    // Give the OS recognizer time to release its mic before AudioRecord starts.
                    handler.postDelayed({ if (allowed()) wake(command) }, 160)
                }
            }
            override fun onError(error: Int) {
                if (recognizer !== engine) return
                val delay = WakeRetry.delayMs(error, if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) 0 else ++errors)
                if (delay == null) { stop(); unavailable() }
                else finish(delay)
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        engine.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        return true
    }
}
