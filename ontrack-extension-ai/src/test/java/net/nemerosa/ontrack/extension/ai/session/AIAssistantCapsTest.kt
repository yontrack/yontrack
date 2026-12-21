package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.provider.AIToolResult
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AIAssistantCapsTest {

    private val now = LocalDateTime.of(2026, 12, 20, 15, 0)

    private val caps = AIAssistantCaps(
        AIConfigProperties().apply {
            maxTurnsPerSession = 3
            maxToolCallsPerTurn = 2
            maxTokensPerTurn = 100
            dailyTokenBudget = 1000
        }
    )

    private fun budget(used: Long) = AIAssistantDailyBudget.of(budget = 1000, used = used, now = now)

    private fun reply(turn: Int, inputTokens: Long, outputTokens: Long, vararg calls: String) = AIAssistantSessionStep(
        number = 0,
        turn = turn,
        kind = AIAssistantSessionStepKind.MODEL_REPLY,
        timestamp = now,
        text = null,
        toolCalls = calls.map { AIToolCall(it, "test_echo", "{}".parseAsJson()) },
        inputTokens = inputTokens,
        outputTokens = outputTokens,
    )

    private fun result(turn: Int, call: String) = AIAssistantSessionStep(
        number = 0,
        turn = turn,
        kind = AIAssistantSessionStepKind.TOOL_RESULTS,
        timestamp = now,
        text = null,
        toolResults = listOf(AIToolResult(call, "test_echo", "{}")),
    )

    @Test
    fun `No cap reached before the first call of a turn`() {
        assertNull(caps.beforeModelCall(turn = 1, turnSteps = emptyList(), budget = budget(0)))
    }

    @Test
    fun `The last turn allowed is processed`() {
        assertNull(caps.beforeModelCall(turn = 3, turnSteps = emptyList(), budget = budget(0)))
    }

    @Test
    fun `A turn beyond the maximum of the session is not processed`() {
        assertEquals(
            AIAssistantCap.TURNS_PER_SESSION,
            caps.beforeModelCall(turn = 4, turnSteps = emptyList(), budget = budget(0))
        )
    }

    @Test
    fun `The tokens of the turn are those of its model replies`() {
        val steps = listOf(reply(2, 40, 9, "c1"), result(2, "c1"))
        assertNull(caps.beforeModelCall(turn = 2, turnSteps = steps, budget = budget(0)), "49 tokens of 100")
        val more = steps + listOf(reply(2, 45, 6, "c2"), result(2, "c2"))
        assertEquals(
            AIAssistantCap.TOKENS_PER_TURN,
            caps.beforeModelCall(turn = 2, turnSteps = more, budget = budget(0)),
            "100 tokens of 100"
        )
    }

    @Test
    fun `An exhausted daily budget stops the turn`() {
        assertNull(caps.beforeModelCall(turn = 1, turnSteps = emptyList(), budget = budget(999)))
        assertEquals(
            AIAssistantCap.DAILY_BUDGET,
            caps.beforeModelCall(turn = 1, turnSteps = emptyList(), budget = budget(1000))
        )
    }

    @Test
    fun `The turns of the session are checked first`() {
        val steps = listOf(reply(4, 100, 100))
        assertEquals(
            AIAssistantCap.TURNS_PER_SESSION,
            caps.beforeModelCall(turn = 4, turnSteps = steps, budget = budget(1000))
        )
    }

    @Test
    fun `The tool calls of the turn are counted from their stored results`() {
        val steps = listOf(reply(1, 1, 1, "c1", "c2", "c3"), result(1, "c1"))
        assertNull(caps.beforeToolCall(steps), "One call of two run")
        assertEquals(AIAssistantCap.TOOL_CALLS_PER_TURN, caps.beforeToolCall(steps + result(1, "c2")))
    }

    @Test
    fun `The messages name the cap and its value in plain words`() {
        assertEquals(
            "This conversation has reached its limit of 3 turns. Start a new conversation to go on - your draft is kept.",
            caps.message(AIAssistantCap.TURNS_PER_SESSION, budget(0))
        )
        assertEquals(
            "This answer was stopped: it reached the limit of 2 tool calls in one turn. Send a message to go on.",
            caps.message(AIAssistantCap.TOOL_CALLS_PER_TURN, budget(0))
        )
        assertEquals(
            "This answer was stopped: it reached the limit of 100 tokens in one turn. Send a message to go on.",
            caps.message(AIAssistantCap.TOKENS_PER_TURN, budget(0))
        )
        assertEquals(
            "Your daily budget of 1000 tokens is used up. It is renewed at midnight UTC.",
            caps.message(AIAssistantCap.DAILY_BUDGET, budget(1000))
        )
    }
}
