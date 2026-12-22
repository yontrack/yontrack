package net.nemerosa.ontrack.job.support

import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

class MonitoredRunTest {

    @Test
    fun runListenerOnSuccess() {
        val task = Runnable { println("Success") }
        val runListener = mockk<MonitoredRunListener>(relaxed = true)
        val run = MonitoredRun(task, runListener)
        run.run()
        verify(exactly = 1) { runListener.onStart() }
        verify(exactly = 1) { runListener.onSuccess(any()) }
        verify(exactly = 0) { runListener.onFailure(any()) }
        verify(exactly = 1) { runListener.onCompletion() }
    }

    @Test
    fun runListenerOnFailure() {
        val task = Runnable {
            throw RuntimeException("Failed")
        }
        val runListener = mockk<MonitoredRunListener>(relaxed = true)
        val run = MonitoredRun(task, runListener)
        try {
            run.run()
            fail<Unit>("Should have thrown an exception")
        } catch (ex: RuntimeException) {
            assertEquals("Failed", ex.message)
        }
        verify(exactly = 1) { runListener.onStart() }
        verify(exactly = 0) { runListener.onSuccess(any()) }
        verify(exactly = 1) { runListener.onFailure(any()) }
        verify(exactly = 1) { runListener.onCompletion() }
    }

}
