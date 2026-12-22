package net.nemerosa.ontrack.common

import java.util.*
import java.util.concurrent.*

object FutureUtils {

    fun <T> wait(message: String, task: Optional<out Future<out T>>): T =
        if (task.isPresent) {
            wait(message, task.get())
        } else {
            throw TaskNotScheduledException(message)
        }

    fun <T> wait(message: String, task: Future<out T>): T = wait(message, task, 300)

    fun <T> wait(message: String, task: Future<out T>, seconds: Long): T {
        try {
            return task.get(seconds, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            throw TaskInterruptedException(message)
        } catch (_: CancellationException) {
            throw TaskCancelledException(message)
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is RuntimeException) {
                throw cause
            } else {
                throw TaskExecutionException(message, cause)
            }
        } catch (_: TimeoutException) {
            throw TaskTimeoutException(message, seconds)
        }
    }
}
