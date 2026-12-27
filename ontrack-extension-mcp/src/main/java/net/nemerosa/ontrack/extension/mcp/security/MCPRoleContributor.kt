package net.nemerosa.ontrack.extension.mcp.security

import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.model.security.GlobalFunction
import net.nemerosa.ontrack.model.security.RoleContributor
import org.springframework.stereotype.Component

/**
 * [McpUse] is granted by the `AI_ASSISTANT_USER` role of the AI assistant. The administrator gets it
 * without being listed, as it gets every contributed function.
 */
@Component
class MCPRoleContributor : RoleContributor {

    override val globalFunctionContributionsForGlobalRoles: Map<String, List<Class<out GlobalFunction>>>
        get() = mapOf(
            AIRoleContributor.AI_ASSISTANT_USER to listOf(McpUse::class.java),
        )
}
