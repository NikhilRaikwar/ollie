package ai.ollie.app

import android.os.SystemClock

/** A scan has its own playback lifetime, separate from overlay task generations. */
internal object ScanSpeaker {
    private var current: VoicePlayback? = null
    private var finished: ((Boolean) -> Unit)? = null
    @Volatile private var quietUntil = 0L
    @Volatile private var playing = false

    fun blocksMic() = playing || SystemClock.elapsedRealtime() < quietUntil

    fun stop() {
        current?.stop()
        finish(true)
    }

    private fun finish(ok: Boolean) {
        if (current == null) return
        current = null
        quietUntil = SystemClock.elapsedRealtime() + 400
        playing = false
        val callback = finished
        finished = null
        callback?.invoke(ok)
    }

    fun read(baseUrl: String, text: String, language: String, done: (Boolean) -> Unit) {
        stop()
        lateinit var playback: VoicePlayback
        playback = VoicePlayback(baseUrl, text, language, {}, { played ->
            if (current === playback) finish(played)
        })
        current = playback
        finished = done
        playing = true
        playback.start()
    }
}
