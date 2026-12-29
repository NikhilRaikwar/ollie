package ai.ollie.app

import ai.ollie.app.AudioController.Owner

/** A scan has its own playback lifetime, separate from overlay task generations. */
internal object ScanSpeaker {
    private var current: VoicePlayback? = null
    private var finished: ((Boolean) -> Unit)? = null
    private val audio = AudioController.shared
    fun blocksMic() = audio.owns(Owner.SCAN) || audio.cooling()

    fun stop() {
        current?.stop()
        finish(true)
    }

    private fun finish(ok: Boolean) {
        if (current == null) return
        current = null
        audio.release(Owner.SCAN)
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
        if (!audio.acquire(Owner.SCAN, ::stop)) { finish(false); return }
        playback.start()
    }
}
