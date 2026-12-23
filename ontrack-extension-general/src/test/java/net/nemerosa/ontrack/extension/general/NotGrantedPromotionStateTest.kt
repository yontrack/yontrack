package net.nemerosa.ontrack.extension.general

import io.mockk.mockk
import net.nemerosa.ontrack.model.structure.ValidationRun
import net.nemerosa.ontrack.model.structure.ValidationStamp
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotGrantedPromotionStateTest {

    private fun notRun() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), lastRun = null, passed = false)
    private fun failed() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), mockk<ValidationRun>(), passed = false)
    private fun inFlight() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), lastRun = null, passed = false, expectation = ValidationExpectationState.WAITING)
    private fun stuck() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), lastRun = null, passed = false, expectation = ValidationExpectationState.STUCK)
    private fun scheduled() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), lastRun = null, passed = false, expectation = ValidationExpectationState.SCHEDULED)
    private fun superseded() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), lastRun = null, passed = false, expectation = ValidationExpectationState.SUPERSEDED)
    private fun running() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), lastRun = null, passed = false, expectation = ValidationExpectationState.RUNNING)
    private fun rerunningPassed() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), mockk<ValidationRun>(), passed = true, expectation = ValidationExpectationState.RUNNING)
    private fun rerunningFailed() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), mockk<ValidationRun>(), passed = false, expectation = ValidationExpectationState.RUNNING)
    private fun passed() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), mockk<ValidationRun>(), passed = true)

    @Test
    fun `A validation stamp condition fails when its last run does not pass`() {
        assertTrue(failed().failed)
    }

    @Test
    fun `A validation stamp condition which never ran does not fail`() {
        assertFalse(notRun().failed)
    }

    @Test
    fun `A validation stamp condition which passes does not fail`() {
        assertFalse(passed().failed)
    }

    @Test
    fun `Missing when nothing is required among the validations`() {
        assertEquals(NotGrantedPromotionState.MISSING, NotGrantedPromotionState.of(emptyList()))
    }

    @Test
    fun `Missing when a required validation has not run`() {
        assertEquals(NotGrantedPromotionState.MISSING, NotGrantedPromotionState.of(listOf(passed(), notRun())))
    }

    @Test
    fun `Failed when one required validation failed, whatever the others`() {
        assertEquals(
            NotGrantedPromotionState.FAILED,
            NotGrantedPromotionState.of(listOf(passed(), notRun(), failed()))
        )
    }

    @Test
    fun `Pending when a required validation is in flight`() {
        assertEquals(
            NotGrantedPromotionState.PENDING,
            NotGrantedPromotionState.of(listOf(passed(), notRun(), inFlight()))
        )
    }

    @Test
    fun `Blocked when a required validation is stuck, even with another one in flight`() {
        assertEquals(
            NotGrantedPromotionState.BLOCKED,
            NotGrantedPromotionState.of(listOf(inFlight(), stuck(), notRun()))
        )
    }

    @Test
    fun `Failed wins over blocked`() {
        assertEquals(
            NotGrantedPromotionState.FAILED,
            NotGrantedPromotionState.of(listOf(stuck(), failed()))
        )
    }

    @Test
    fun `The states are declared in precedence order`() {
        assertEquals(
            listOf(
                NotGrantedPromotionState.FAILED,
                NotGrantedPromotionState.SUPERSEDED,
                NotGrantedPromotionState.BLOCKED,
                NotGrantedPromotionState.SCHEDULED,
                NotGrantedPromotionState.PENDING,
                NotGrantedPromotionState.MISSING,
            ),
            NotGrantedPromotionState.entries.toList()
        )
    }

    @Test
    fun `Scheduled when a required validation waits for its scheduled run, over pending`() {
        assertEquals(
            NotGrantedPromotionState.SCHEDULED,
            NotGrantedPromotionState.of(listOf(inFlight(), scheduled(), notRun()))
        )
    }

    @Test
    fun `Blocked wins over scheduled`() {
        assertEquals(NotGrantedPromotionState.BLOCKED, NotGrantedPromotionState.of(listOf(scheduled(), stuck())))
    }

    @Test
    fun `Superseded wins over blocked`() {
        assertEquals(NotGrantedPromotionState.SUPERSEDED, NotGrantedPromotionState.of(listOf(stuck(), superseded(), scheduled())))
    }

    @Test
    fun `Failed wins over superseded`() {
        assertEquals(NotGrantedPromotionState.FAILED, NotGrantedPromotionState.of(listOf(superseded(), failed())))
    }

    @Test
    fun `A running validation without any run makes the promotion pending`() {
        assertEquals(NotGrantedPromotionState.PENDING, NotGrantedPromotionState.of(listOf(running(), notRun())))
    }

    @Test
    fun `A re-run leaves the promotion to the last run`() {
        assertEquals(NotGrantedPromotionState.MISSING, NotGrantedPromotionState.of(listOf(rerunningPassed(), notRun())))
        assertEquals(NotGrantedPromotionState.FAILED, NotGrantedPromotionState.of(listOf(rerunningFailed(), notRun())))
    }
}
