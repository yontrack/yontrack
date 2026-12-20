package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import org.springframework.stereotype.Component

/**
 * Usage of the model per account, as stored with each call (`AI_ASSISTANT_USAGE`): the daily budget
 * is computed from it at each check, never kept in memory (ADR 0021). Deleting a session does not
 * remove its usage.
 *
 * No security check here: the callers check the account.
 */
@Component
class AIAssistantUsage(
    private val config: AIConfigProperties,
    private val repository: AIAssistantSessionRepository,
) {

    /**
     * Daily budget of an account, now.
     */
    fun dailyBudget(accountId: Int): AIAssistantDailyBudget {
        val now = Time.now()
        return AIAssistantDailyBudget.of(
            budget = config.dailyTokenBudget,
            used = repository.getUsedTokens(accountId, AIAssistantDailyBudget.windowStart(now)),
            now = now,
        )
    }
}
