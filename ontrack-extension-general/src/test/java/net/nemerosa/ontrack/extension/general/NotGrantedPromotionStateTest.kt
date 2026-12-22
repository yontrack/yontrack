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
    private fun inFlight() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), lastRun = null, passed = false, expectation = ValidationExpectationState.IN_FLIGHT)
    private fun stuck() = AutoPromotionValidationStampCondition(mockk<ValidationStamp>(), lastRun = null, passed = false, expectation = ValidationExpectationState.STUCK)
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
                NotGrantedPromotionState.BLOCKED,
                NotGrantedPromotionState.PENDING,
                NotGrantedPromotionState.MISSING,
            ),
            NotGrantedPromotionState.entries.toList()
        )
    }
}
