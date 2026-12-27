package ai.ollie.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

internal class TaskCoordinator {
    private val generationId = AtomicLong(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null
    private var observer: Job? = null
    val generation: Long get() = generationId.get()

    fun interrupt(): Long {
        val next = generationId.incrementAndGet()
        task?.cancel()
        observer?.cancel()
        task = null
        observer = null
        BackendClient.cancelAll()
        return next
    }

    fun isCurrent(id: Long) = id == generation
    fun runCurrent(id: Long, block: suspend CoroutineScope.() -> Unit) {
        if (!isCurrent(id)) return
        task?.cancel()
        task = scope.launch { if (isCurrent(id)) block() }
    }
    fun observe(id: Long, block: suspend CoroutineScope.() -> Unit) {
        if (!isCurrent(id)) return
        observer?.cancel()
        observer = scope.launch { if (isCurrent(id)) block() }
    }
    fun launch(block: suspend CoroutineScope.(Long) -> Unit): Long {
        val id = interrupt()
        task = scope.launch { block(id) }
        return id
    }
    fun close() { interrupt(); scope.cancel() }
}
