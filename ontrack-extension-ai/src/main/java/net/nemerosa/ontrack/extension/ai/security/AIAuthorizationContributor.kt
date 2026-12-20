package net.nemerosa.ontrack.extension.ai.security

import net.nemerosa.ontrack.extension.ai.AIService
import net.nemerosa.ontrack.model.security.AuthenticatedUser
import net.nemerosa.ontrack.model.security.Authorization
import net.nemerosa.ontrack.model.security.AuthorizationContributor
import net.nemerosa.ontrack.model.security.GlobalAuthorizationContext
import org.springframework.stereotype.Component

/**
 * Global `assistant/use` authorization, for the UI to know whether the current user may use the
 * assistant: the same answer as [AIService.getAvailability] - enabled, licensed and [AssistantUse]
 * granted.
 */
@Component
class AIAuthorizationContributor(
    private val aiService: AIService,
) : AuthorizationContributor {

    override fun appliesTo(context: Any): Boolean = context is GlobalAuthorizationContext

    override fun getAuthorizations(user: AuthenticatedUser, context: Any): List<Authorization> = listOf(
        Authorization(
            name = ASSISTANT,
            action = USE,
            authorized = aiService.getAvailability().available,
        )
    )

    companion object {
        const val ASSISTANT = "assistant"
        const val USE = "use"
    }
}
