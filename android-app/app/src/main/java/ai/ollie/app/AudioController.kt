package ai.ollie.app

/** Main-thread arbitration. The recorder thread may check ownership but cannot acquire it. */
internal class AudioController(private val clock: () -> Long) {
    enum class Owner { WAKE, MIC, REPLY, SCAN }
    @Volatile private var owner: Owner? = null
    @Volatile private var quietUntil = 0L
    private var interrupt: (() -> Unit)? = null

    fun owns(kind: Owner) = owner == kind
    fun cooling() = clock() < quietUntil
    fun acquire(kind: Owner, cancel: () -> Unit): Boolean {
        if (kind == Owner.MIC || kind == Owner.WAKE) {
            if (cooling() || (owner != null && owner != Owner.WAKE)) return false
        }
        if (kind == Owner.SCAN && owner in listOf(Owner.REPLY, Owner.MIC)) return false
        val previous = interrupt
        owner = null
        interrupt = null
        previous?.invoke()
        owner = kind
        interrupt = cancel
        return true
    }

    fun release(kind: Owner) {
        if (owner != kind) return
        if (kind == Owner.REPLY || kind == Owner.SCAN) quietUntil = clock() + 650
        interrupt = null
        owner = null
    }

    companion object {
        val shared = AudioController { android.os.SystemClock.elapsedRealtime() }
    }
}
