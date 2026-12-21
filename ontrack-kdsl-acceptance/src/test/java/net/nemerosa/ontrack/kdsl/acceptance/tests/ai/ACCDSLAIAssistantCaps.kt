package net.nemerosa.ontrack.kdsl.acceptance.tests.ai

import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantCap
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantSessionStepKind
import net.nemerosa.ontrack.kdsl.spec.extension.ai.AIAssistantSession
import net.nemerosa.ontrack.kdsl.spec.extension.ai.aiAssistant
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The caps of the assistant, through the API (#2255).
 *
 * The test stack sets 5 turns per session, a cap only reached through round trips. The others keep
 * their defaults, and are reached by the scripted usage of one reply: 25 tool calls in a turn,
 * 500 000 tokens in a turn, a daily budget of 2 000 000 tokens.
 */
class ACCDSLAIAssistantCaps : AbstractACCDSLAIAssistantTestSupport() {

    private fun AIAssistantSession.assertCapReached(cap: AIAssistantCap, turn: Int) {
        val last = steps.last()
        assertEquals(AIAssistantSessionStepKind.CAP_REACHED, last.kind, summary())
        assertEquals(cap, last.cap)
        assertEquals(turn, last.turn)
    }

    @Test
    fun `The turns of a session`() {
        val user = assistantUser()
        var session = user.designerSession().sendAndWait("[mock:turns] One")
        (2..5).forEach { turn ->
            session = session.sendAndWait("Turn $turn")
            assertEquals("Turn $turn.", session.steps.last().text)
        }
        session = session.sendAndWait("One too many")
        session.assertCapReached(AIAssistantCap.TURNS_PER_SESSION, turn = 6)
        assertEquals(
            "This conversation has reached its limit of 5 turns. Start a new conversation to go on - your draft is kept.",
            session.steps.last().text
        )
        // No call to the model
        assertEquals(listOf(AIAssistantSessionStepKind.USER_MESSAGE, AIAssistantSessionStepKind.CAP_REACHED), session.turn(6).map { it.kind })
    }

    @Test
    fun `The tool calls of a turn`() {
        val user = assistantUser()
        val session = user.designerSession().sendAndWait("[mock:tool-calls]")
        session.assertCapReached(AIAssistantCap.TOOL_CALLS_PER_TURN, turn = 1)
        assertEquals(25, session.steps.sumOf { it.toolResults.size }, "25 tool calls run, not the 26th")
        assertFalse(session.steps.any { it.text == "Never reached." })
    }

    @Test
    fun `The tokens of a turn`() {
        val user = assistantUser()
        val session = user.designerSession().sendAndWait("[mock:tokens]")
        session.assertCapReached(AIAssistantCap.TOKENS_PER_TURN, turn = 1)
        // The call which crossed the cap was not cut short: its tool ran
        assertEquals(1, session.steps.sumOf { it.toolResults.size })
        assertEquals(500_000, session.totalTokens)
        assertFalse(session.steps.any { it.text == "Never reached." })
        // The session goes on: the next message is a new turn
        assertEquals(AIAssistantSessionStepKind.MODEL_REPLY, session.sendAndWait("Again").steps.last().kind)
    }

    @Test
    fun `The daily budget, across the sessions of a user, deleted ones included`() {
        val user = assistantUser()
        val before = user.aiAssistant.dailyBudget()
        assertEquals(2_000_000, before.budget)
        assertEquals(0, before.used)
        assertFalse(before.exhausted)

        val session = user.designerSession().sendAndWait("[mock:budget]")
        assertEquals("That was expensive.", session.steps.last().text, "The call crossing the budget is not cut short")
        val used = user.aiAssistant.dailyBudget()
        assertEquals(2_000_000, used.used)
        assertEquals(0, used.remaining)
        assertTrue(used.exhausted)

        // The next turn stops before calling the model
        session.sendAndWait("Again").assertCapReached(AIAssistantCap.DAILY_BUDGET, turn = 2)
        // ... in any session of the user
        user.designerSession().sendAndWait("[mock:hello]").assertCapReached(AIAssistantCap.DAILY_BUDGET, turn = 1)
        // Deleting the session gives nothing back
        session.delete()
        assertTrue(user.aiAssistant.dailyBudget().exhausted)

        // Another user has their own budget
        val other = assistantUser()
        assertEquals("Hello.", other.designerSession().sendAndWait("[mock:hello]").steps.last().text)
    }
}
