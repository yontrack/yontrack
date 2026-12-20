package net.nemerosa.ontrack.extension.ai.session

import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AIAssistantDailyBudgetTest {

    private val now = LocalDateTime.of(2026, 12, 20, 15, 42, 7)

    @Test
    fun `The window is the current UTC day`() {
        assertEquals(LocalDateTime.of(2026, 12, 20, 0, 0), AIAssistantDailyBudget.windowStart(now))
    }

    @Test
    fun `At midnight, the window is the day which starts`() {
        val midnight = LocalDateTime.of(2026, 12, 21, 0, 0)
        assertEquals(midnight, AIAssistantDailyBudget.windowStart(midnight))
    }

    @Test
    fun `The budget is renewed at the next midnight UTC`() {
        val budget = AIAssistantDailyBudget.of(budget = 1000, used = 0, now = now)
        assertEquals(LocalDateTime.of(2026, 12, 21, 0, 0), budget.resetsAt)
    }

    @Test
    fun `Nothing used, the whole budget remains`() {
        val budget = AIAssistantDailyBudget.of(budget = 1000, used = 0, now = now)
        assertEquals(1000, budget.remaining)
        assertFalse(budget.exhausted)
    }

    @Test
    fun `What remains is the budget minus what was used`() {
        val budget = AIAssistantDailyBudget.of(budget = 1000, used = 358, now = now)
        assertEquals(1000, budget.budget)
        assertEquals(358, budget.used)
        assertEquals(642, budget.remaining)
        assertFalse(budget.exhausted)
    }

    @Test
    fun `A budget used exactly is exhausted`() {
        val budget = AIAssistantDailyBudget.of(budget = 1000, used = 1000, now = now)
        assertEquals(0, budget.remaining)
        assertTrue(budget.exhausted)
    }

    @Test
    fun `A budget overshot by the last call remains at zero`() {
        val budget = AIAssistantDailyBudget.of(budget = 1000, used = 1250, now = now)
        assertEquals(1250, budget.used)
        assertEquals(0, budget.remaining)
        assertTrue(budget.exhausted)
    }
}
