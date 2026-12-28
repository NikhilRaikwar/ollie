package ai.ollie.app

import android.content.Context
import android.content.Intent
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

// Only the installed offline recognizer can listen between requests.
internal class WakeListener(
    private val context: Context,
    private val allowed: () -> Boolean,
    private val interrupt: () -> Unit,
    private val wake: (String?) -> Unit,
    private val abandoned: () -> Unit,
    private val unavailable: () -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var activated = false
    private var next = 0L
    private val deadline = Runnable {
        if (activated && allowed()) deliver(null)
        else release()
    }
    private fun deliver(command: String?) {
        activated = false
        next = SystemClock.elapsedRealtime() + 900
        release()
        wake(command)
    }
    private var errors = 0
    private fun release() {
        handler.removeCallbacks(deadline)
        if (activated) {
            activated = false
            abandoned()
        }
        val old = recognizer
        recognizer = null
        runCatching { old?.cancel() }
        runCatching { old?.destroy() }
    }
    fun stop() {
        handler.removeCallbacksAndMessages(null)
        release()
    }
    fun start() {
        stop()
        errors = 0
        handler.post(poll)
    }
    private val poll = object : Runnable {
        override fun run() {
            if (!allowed()) release()
            else if (recognizer == null && SystemClock.elapsedRealtime() >= next) {
                if (runCatching { listen() }.isFailure) { stop(); unavailable(); return }
            }
            handler.postDelayed(this, 350)
        }
    }
    private fun listen() {
        check(android.os.Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
        val engine = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        recognizer = engine
        handler.postDelayed(deadline, 15000)
        engine.setRecognitionListener(object : RecognitionListener {
            fun finish(delay: Long) {
                next = SystemClock.elapsedRealtime() + delay
                release()
            }
            fun checkWake(bundle: Bundle?, final: Boolean) {
                if (recognizer !== engine) return
                val heard = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                val command = WakePhrase.command(heard)
                if (!allowed()) { finish(500); return }
                if (command != null && !activated) {
                    activated = true
                    errors = 0
                    handler.removeCallbacks(deadline)
                    handler.postDelayed(deadline, 8000)
                    interrupt()
                }
                if (final) {
                    if (activated) deliver(command) else finish(350)
                }
            }
            override fun onPartialResults(results: Bundle?) = checkWake(results, false)
            override fun onResults(results: Bundle?) = checkWake(results, true)
            override fun onError(error: Int) {
                if (recognizer !== engine) return
                if (activated && allowed()) { deliver(null); return }
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    errors = 0
                    finish(500)
                } else if (++errors >= 3) { stop(); unavailable() }
                else finish(2500)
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
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
    }
}
