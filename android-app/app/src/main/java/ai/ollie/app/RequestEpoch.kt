package ai.ollie.app

import java.util.concurrent.atomic.AtomicLong

internal class RequestEpoch {
    private val counter = AtomicLong()
    fun current() = counter.get()
    fun accepts(turn: Long) = current() == turn
    fun stop() { counter.incrementAndGet() }
}

internal object Latency {
    fun start() = android.os.SystemClock.elapsedRealtime()
    fun log(stage: String, since: Long) {
        if (since > 0) android.util.Log.d("OllieLatency", "stage=$stage ms=${start() - since}")
    }
}
