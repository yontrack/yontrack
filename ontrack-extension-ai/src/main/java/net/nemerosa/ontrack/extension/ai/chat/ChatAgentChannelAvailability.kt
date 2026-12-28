package net.nemerosa.ontrack.extension.ai.chat

import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentChannelAvailability
import net.nemerosa.ontrack.extension.ai.license.AILicense
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component

/**
 * The chat channel (#2311) is served when the AI assistant is enabled - its provider exists - and
 * licensed: the pages of the agent actions then show, for the writes of the chat.
 */
@Component
class ChatAgentChannelAvailability(
    private val aiProvider: ObjectProvider<AIProvider>,
    private val aiLicense: AILicense,
) : AgentChannelAvailability {

    override val channel: AgentChannel = AgentChannel.CHAT

    override val available: Boolean
        get() = aiProvider.ifAvailable != null && aiLicense.aiEnabled
}
