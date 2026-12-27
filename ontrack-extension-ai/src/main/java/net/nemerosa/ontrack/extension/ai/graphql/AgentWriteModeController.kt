package net.nemerosa.ontrack.extension.ai.graphql

import net.nemerosa.ontrack.common.UserException
import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteMode
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeInfo
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeService
import net.nemerosa.ontrack.graphql.payloads.PayloadInterface
import net.nemerosa.ontrack.graphql.payloads.PayloadUserError
import net.nemerosa.ontrack.graphql.payloads.toPayloadErrors
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller

/**
 * Write modes of the agents (`extension-ai.graphqls`, #2304).
 */
@Controller
class AgentWriteModeController(
    private val agentWriteModeService: AgentWriteModeService,
) {

    @QueryMapping
    fun agentWriteModes(@Argument agentId: Int?): List<AgentWriteModeInfo> =
        agentWriteModeService.getWriteModes(agentId)

    @MutationMapping
    fun setAgentWriteMode(@Argument input: SetAgentWriteModeInput): SetAgentWriteModePayload =
        try {
            SetAgentWriteModePayload(
                writeMode = agentWriteModeService.setWriteMode(input.channel, input.mode, input.agentId)
            )
        } catch (any: UserException) {
            SetAgentWriteModePayload(any.toPayloadErrors())
        }
}

data class SetAgentWriteModeInput(
    val channel: AgentChannel,
    val mode: AgentWriteMode,
    val agentId: Int?,
)

class SetAgentWriteModePayload(
    errors: List<PayloadUserError>? = null,
    val writeMode: AgentWriteModeInfo? = null,
) : PayloadInterface(errors)
