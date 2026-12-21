package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import java.time.LocalDateTime

/**
 * Cap on the use of the assistant, set by the static configuration ([AIConfigProperties]). A cap
 * reached ends the turn with a [CAP_REACHED][AIAssistantSessionStepKind.CAP_REACHED] step.
 */
enum class AIAssistantCap {
    /** Maximum number of turns of a session ([AIConfigProperties.maxTurnsPerSession]) */
    TURNS_PER_SESSION,

    /** Maximum number of tool calls in a turn ([AIConfigProperties.maxToolCallsPerTurn]) */
    TOOL_CALLS_PER_TURN,

    /** Maximum number of tokens in a turn ([AIConfigProperties.maxTokensPerTurn]) */
    TOKENS_PER_TURN,

    /** Daily token budget of the user ([AIConfigProperties.dailyTokenBudget]) */
    DAILY_BUDGET,
}

/**
 * Daily token budget of a user: what it is, what was used of it today, and what remains.
 *
 * The day is the UTC day, all the times of Yontrack being UTC: the budget is renewed at midnight UTC.
 *
 * @property budget Tokens a user may use in a day
 * @property used Tokens used today: the input and output tokens of every call to the model
 * @property remaining Tokens which remain today, never negative - the last call of a turn may overshoot
 * the budget, a call being stopped before it starts, never while it runs
 * @property resetsAt When the budget is renewed: the next midnight UTC
 */
data class AIAssistantDailyBudget(
    val budget: Long,
    val used: Long,
    val remaining: Long,
    val resetsAt: LocalDateTime,
) {
    /** Whether nothing remains */
    val exhausted: Boolean get() = remaining <= 0

    companion object {

        /**
         * Start of the window of the budget containing [now]: the start of its UTC day.
         */
        fun windowStart(now: LocalDateTime): LocalDateTime = now.toLocalDate().atStartOfDay()

        /**
         * The budget, given what was used in the window of [now].
         */
        fun of(budget: Long, used: Long, now: LocalDateTime) = AIAssistantDailyBudget(
            budget = budget,
            used = used,
            remaining = (budget - used).coerceAtLeast(0),
            resetsAt = windowStart(now).plusDays(1),
        )
    }
}

/**
 * Checks of the caps, from what is stored - never from what is counted in memory (ADR 0021): a turn
 * resumed on another replica is checked against the same numbers.
 */
class AIAssistantCaps(
    private val config: AIConfigProperties,
) {

    /**
     * Cap reached before a call to the model, if any - checked in this order: the turns of the
     * session, the tokens of the turn, the daily budget.
     *
     * @param turn Number of the turn, from 1
     * @param turnSteps Stored steps of the turn
     * @param budget Daily budget of the owner of the session
     */
    fun beforeModelCall(turn: Int, turnSteps: List<AIAssistantSessionStep>, budget: AIAssistantDailyBudget): AIAssistantCap? =
        when {
            turn > config.maxTurnsPerSession -> AIAssistantCap.TURNS_PER_SESSION
            turnTokens(turnSteps) >= config.maxTokensPerTurn -> AIAssistantCap.TOKENS_PER_TURN
            budget.exhausted -> AIAssistantCap.DAILY_BUDGET
            else -> null
        }

    /**
     * Cap reached before a tool call, if any: the tool calls of the turn, counted from their
     * stored results.
     *
     * @param turnSteps Stored steps of the turn
     */
    fun beforeToolCall(turnSteps: List<AIAssistantSessionStep>): AIAssistantCap? =
        if (turnToolCalls(turnSteps) >= config.maxToolCallsPerTurn) {
            AIAssistantCap.TOOL_CALLS_PER_TURN
        } else {
            null
        }

    /**
     * Message of the step ending a turn on a cap, for the user.
     */
    fun message(cap: AIAssistantCap, budget: AIAssistantDailyBudget): String = when (cap) {
        AIAssistantCap.TURNS_PER_SESSION ->
            "This conversation has reached its limit of ${config.maxTurnsPerSession} turns. Start a new conversation to go on - your draft is kept."

        AIAssistantCap.TOOL_CALLS_PER_TURN ->
            "This answer was stopped: it reached the limit of ${config.maxToolCallsPerTurn} tool calls in one turn. Send a message to go on."

        AIAssistantCap.TOKENS_PER_TURN ->
            "This answer was stopped: it reached the limit of ${config.maxTokensPerTurn} tokens in one turn. Send a message to go on."

        AIAssistantCap.DAILY_BUDGET ->
            "Your daily budget of ${budget.budget} tokens is used up. It is renewed at midnight UTC."
    }

    private fun turnTokens(turnSteps: List<AIAssistantSessionStep>): Long =
        turnSteps.filter { it.kind == AIAssistantSessionStepKind.MODEL_REPLY }
            .sumOf { it.inputTokens + it.outputTokens }

    private fun turnToolCalls(turnSteps: List<AIAssistantSessionStep>): Int =
        turnSteps.filter { it.kind == AIAssistantSessionStepKind.TOOL_RESULTS }
            .sumOf { it.toolResults.size }
}
