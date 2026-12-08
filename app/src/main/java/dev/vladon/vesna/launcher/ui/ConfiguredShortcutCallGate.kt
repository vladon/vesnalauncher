package dev.vladon.vesna.launcher.ui

import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface ConfiguredCallResult<out T> {
    data class Completed<T>(val result: Result<T>) : ConfiguredCallResult<T>
    data object Busy : ConfiguredCallResult<Nothing>
    data object TimedOut : ConfiguredCallResult<Nothing>
}

/** One daemon worker at most: a hostile synchronous Binder cannot occupy Home or spawn unbounded threads. */
internal object ConfiguredShortcutCallGate {
    private val executor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(1)) { task ->
        Thread(task, "vesna-configured-shortcut").apply { isDaemon = true }
    }

    suspend fun <T> call(
        timeoutMillis: Long = 2_000,
        onLate: (Result<T>) -> Unit = {},
        block: () -> T,
    ): ConfiguredCallResult<T> {
        val state = AtomicInteger(0) // 0 waiting, 1 completed, 2 timed out
        val completion = CompletableDeferred<Result<T>>()
        try {
            executor.execute {
                if (state.get() == 2) {
                    onLate(Result.failure(java.util.concurrent.TimeoutException()))
                    return@execute
                }
                val result = try { Result.success(block()) } catch (error: Exception) { Result.failure(error) }
                if (state.compareAndSet(0, 1)) completion.complete(result) else onLate(result)
            }
        } catch (_: RejectedExecutionException) {
            return ConfiguredCallResult.Busy
        }
        val result = withTimeoutOrNull(timeoutMillis) { completion.await() }
        if (result != null) return ConfiguredCallResult.Completed(result)
        if (state.compareAndSet(0, 2)) return ConfiguredCallResult.TimedOut
        return ConfiguredCallResult.Completed(completion.await())
    }
}
