package net.nemerosa.ontrack.extension.ai.graphql

import net.nemerosa.ontrack.common.UserException
import net.nemerosa.ontrack.extension.ai.agent.AgentActionAuditFilter
import net.nemerosa.ontrack.extension.ai.agent.AgentActionRecord
import net.nemerosa.ontrack.extension.ai.agent.AgentActionService
import net.nemerosa.ontrack.extension.ai.agent.AgentActionStatus
import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentChannelAvailability
import net.nemerosa.ontrack.extension.ai.agent.anyAvailable
import net.nemerosa.ontrack.graphql.payloads.PayloadInterface
import net.nemerosa.ontrack.graphql.payloads.PayloadUserError
import net.nemerosa.ontrack.graphql.payloads.toPayloadErrors
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Controller
import tools.jackson.databind.JsonNode
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Agent actions (`extension-ai.graphqls`, #2305): the pending actions and the history of the current
 * user, their approval and rejection, and the audit.
 */
@Controller
class AgentActionController(
    private val agentActionService: AgentActionService,
    private val channels: ObjectProvider<AgentChannelAvailability>,
) {

    @QueryMapping
    fun agentActionsSummary(): AgentActionsSummary {
        val available = channels.anyAvailable()
        return AgentActionsSummary(
            available = available,
            pendingCount = if (available) agentActionService.getPendingCount() else 0,
        )
    }

    @QueryMapping
    fun pendingAgentActions(): List<GQLAgentAction> =
        agentActionService.getPendingActions().map(GQLAgentAction::of)

    @QueryMapping
    fun agentActionsHistory(@Argument status: AgentActionStatus?): List<GQLAgentAction> =
        agentActionService.getHistory(status).map(GQLAgentAction::of)

    @QueryMapping
    fun agentActionsAudit(
        @Argument filter: AgentActionAuditFilterInput?,
        @Argument offset: Int?,
        @Argument size: Int?,
    ): GQLAgentActionPage {
        val pageOffset = (offset ?: 0).coerceAtLeast(0)
        val pageSize = (size ?: 20).coerceIn(1, 200)
        val page = agentActionService.audit(
            filter = filter?.toFilter() ?: AgentActionAuditFilter(),
            offset = pageOffset,
            size = pageSize,
        )
        val next = pageOffset + pageSize
        return GQLAgentActionPage(
            pageItems = page.items.map(GQLAgentAction::of),
            pageInfo = GQLAgentActionPageInfo(
                totalSize = page.total,
                nextPage = if (next < page.total) GQLAgentActionPageRequest(next, pageSize) else null,
            ),
        )
    }

    @MutationMapping
    fun approveAgentAction(@Argument input: AgentActionDecisionInput): AgentActionPayload =
        payload { agentActionService.approve(input.id) }

    @MutationMapping
    fun rejectAgentAction(@Argument input: AgentActionDecisionInput): AgentActionPayload =
        payload { agentActionService.reject(input.id) }

    private fun payload(code: () -> AgentActionRecord): AgentActionPayload =
        try {
            AgentActionPayload(action = GQLAgentAction.of(code()))
        } catch (any: UserException) {
            AgentActionPayload(any.toPayloadErrors())
        }
}

data class AgentActionsSummary(
    val available: Boolean,
    val pendingCount: Int,
)

data class AgentActionAuditFilterInput(
    val owner: String?,
    val agent: String?,
    val status: AgentActionStatus?,
    val project: String?,
) {
    fun toFilter() = AgentActionAuditFilter(owner = owner, agent = agent, status = status, project = project)
}

data class AgentActionDecisionInput(
    val id: String,
)

class AgentActionPayload(
    errors: List<PayloadUserError>? = null,
    val action: GQLAgentAction? = null,
) : PayloadInterface(errors)

data class GQLAgentActionPage(
    val pageItems: List<GQLAgentAction>,
    val pageInfo: GQLAgentActionPageInfo,
)

data class GQLAgentActionPageInfo(
    val totalSize: Int,
    val nextPage: GQLAgentActionPageRequest?,
)

data class GQLAgentActionPageRequest(
    val offset: Int,
    val size: Int,
)

/**
 * The `AgentAction` GraphQL type: an [AgentActionRecord], flat, its dates in ISO 8601
 */
data class GQLAgentAction(
    val id: String,
    val channel: AgentChannel,
    val tool: String,
    val arguments: JsonNode,
    val summary: String,
    val clientName: String?,
    val agentSession: String?,
    val agentSessionLink: String?,
    val status: AgentActionStatus,
    val created: String,
    val expiresAt: String?,
    val decided: String?,
    val decidedBy: String?,
    val executed: String?,
    val result: String?,
    val error: String?,
    val account: String,
    val accountName: String,
    val agent: Boolean,
    val owner: String,
    val project: String?,
) {
    companion object {
        private fun date(value: LocalDateTime?): String? = value?.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

        fun of(record: AgentActionRecord): GQLAgentAction {
            val action = record.action
            return GQLAgentAction(
                id = action.id,
                channel = action.channel,
                tool = action.tool,
                arguments = action.arguments,
                summary = action.summary,
                clientName = action.clientName,
                agentSession = action.agentSession,
                agentSessionLink = action.agentSessionLink,
                status = action.status,
                created = action.created.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                expiresAt = date(action.expires),
                decided = date(action.decided),
                decidedBy = record.decidedBy,
                executed = date(action.executed),
                result = action.result,
                error = action.error,
                account = record.account,
                accountName = record.accountName,
                agent = record.agent,
                owner = record.owner,
                project = record.project,
            )
        }
    }
}
