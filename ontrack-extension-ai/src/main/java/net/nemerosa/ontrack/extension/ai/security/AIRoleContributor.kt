package net.nemerosa.ontrack.extension.ai.security

import net.nemerosa.ontrack.model.security.GlobalFunction
import net.nemerosa.ontrack.model.security.RoleContributor
import net.nemerosa.ontrack.model.security.RoleDefinition
import net.nemerosa.ontrack.model.security.Roles
import org.springframework.stereotype.Component

/**
 * The [AI_ASSISTANT_USER] global role, holding [AssistantUse] and nothing else: it is meant to be
 * held together with another role (ADR 0023: roles add up).
 *
 * The administrator gets [AssistantUse] without being listed, as it gets every contributed
 * function. No other built-in role gets it.
 */
@Component
class AIRoleContributor : RoleContributor {

    companion object {
        /**
         * Global role allowing to use the AI assistant.
         */
        const val AI_ASSISTANT_USER = "AI_ASSISTANT_USER"
    }

    override val globalRoles: List<RoleDefinition> get() = listOf(
        RoleDefinition(
            id = AI_ASSISTANT_USER,
            name = "AI assistant user",
            description = "Can use the AI assistant",
        )
    )

    override val globalFunctionContributionsForGlobalRoles: Map<String, List<Class<out GlobalFunction>>> get() =
        mapOf(
            AI_ASSISTANT_USER to listOf(AssistantUse::class.java),
            // The audit of the agent actions (#2305): the administrators only
            Roles.GLOBAL_ADMINISTRATOR to listOf(AgentActionsAudit::class.java),
        )
}
