package net.nemerosa.ontrack.common

import org.apache.commons.lang3.concurrent.BasicThreadFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.*
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

class FutureUtilsTest {

    private class TestException : BaseException("")

    private class TestTask(
        private val value: String,
        private val sleep: Long = 500,
        private val exceptionSupplier: (() -> Exception)? = null,
    ) : Callable<String> {
        override fun call(): String {
            Thread.sleep(sleep)
            if (exceptionSupplier != null) {
                throw exceptionSupplier()
            } else {
                return value.uppercase()
            }
        }
    }

    private val executor: ExecutorService = Executors.newFixedThreadPool(
        2,
        BasicThreadFactory.builder().daemon(true).build()
    )

    @Test
    fun taskOptionalEmpty() {
        assertThrows<TaskNotScheduledException> {
            FutureUtils.wait<String>("Test ok", Optional.empty())
        }
    }

    @Test
    fun taskOptionalCompleted() {
        val task = TestTask("ok")
        val future: Future<String> = executor.submit(task)
        val value = FutureUtils.wait("Test ok", Optional.of(future))
        assertEquals("OK", value)
    }

    @Test
    fun taskCompleted() {
        val task = TestTask("ok")
        val future: Future<String> = executor.submit(task)
        val value = FutureUtils.wait("Test ok", future)
        assertEquals("OK", value)
    }

    @Test
    fun taskTimeout() {
        val task = TestTask("timeout", 2000)
        val future: Future<String> = executor.submit(task)
        assertThrows<TaskTimeoutException> { FutureUtils.wait("exception", future, 1) }
    }

    @Test
    fun taskBaseException() {
        val task = TestTask("exception", 500) { TestException() }
        val future: Future<String> = executor.submit(task)
        assertThrows<TestException> { FutureUtils.wait("Test exception", future, 1) }
    }

    @Test
    fun taskCheckedException() {
        val task = TestTask("exception", 500) { IOException() }
        val future: Future<String> = executor.submit(task)
        assertThrows<TaskExecutionException> {
            FutureUtils.wait("exception", future, 1)
        }
    }

    @Test
    fun taskCancelled() {
        val task = TestTask("cancelled", 2000)
        val future: Future<String> = executor.submit(task)
        // Schedules an interruption
        executor.submit {
            try {
                Thread.sleep(500)
            } catch (e: InterruptedException) {
                throw RuntimeException(e)
            }
            future.cancel(true)
        }
        // Waits for the cancellation
        assertThrows<TaskCancelledException> {
            FutureUtils.wait("Test cancelled", future, 3)
        }
    }

}
