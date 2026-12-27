package net.nemerosa.ontrack.extension.ai.ui

import net.nemerosa.ontrack.extension.ai.AIExtensionFeature
import net.nemerosa.ontrack.extension.ai.agent.AgentChannelAvailability
import net.nemerosa.ontrack.extension.ai.agent.anyAvailable
import net.nemerosa.ontrack.extension.ai.security.AgentActionsAudit
import net.nemerosa.ontrack.extension.api.UserMenuItemExtension
import net.nemerosa.ontrack.extension.support.AbstractExtension
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.security.isGlobalFunctionGranted
import net.nemerosa.ontrack.model.support.CoreUserMenuGroups
import net.nemerosa.ontrack.model.support.UserMenuItem
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component

/**
 * The pages of the agent actions (#2305), while an agent channel - the MCP server - is available:
 *
 * - *Agent actions*, `/extension/ai/agent-actions`, in the user group, for every authenticated user:
 *   their pending actions and their history;
 * - *Agent actions audit*, `/extension/ai/agent-actions-audit`, in the information group, for the
 *   holders of [AgentActionsAudit].
 */
@Component
class AIAgentActionsUserMenuItemExtension(
    aiExtensionFeature: AIExtensionFeature,
    private val securityService: SecurityService,
    private val channels: ObjectProvider<AgentChannelAvailability>,
) : AbstractExtension(aiExtensionFeature), UserMenuItemExtension {

    override val items: List<UserMenuItem>
        get() {
            if (!securityService.isLogged || !channels.anyAvailable()) {
                return emptyList()
            }
            return listOfNotNull(
                UserMenuItem(
                    groupId = CoreUserMenuGroups.USER,
                    extension = feature,
                    id = ACTIONS_ID,
                    name = ACTIONS_NAME,
                ),
                UserMenuItem(
                    groupId = CoreUserMenuGroups.INFORMATION,
                    extension = feature,
                    id = AUDIT_ID,
                    name = AUDIT_NAME,
                ).takeIf { securityService.isGlobalFunctionGranted<AgentActionsAudit>() },
            )
        }

    companion object {
        const val ACTIONS_ID = "agent-actions"
        const val ACTIONS_NAME = "Agent actions"
        const val AUDIT_ID = "agent-actions-audit"
        const val AUDIT_NAME = "Agent actions audit"
    }
}
