package net.nemerosa.ontrack.extension.ai.graphql

import net.nemerosa.ontrack.common.UserException
import net.nemerosa.ontrack.extension.ai.agent.AgentActionService
import net.nemerosa.ontrack.extension.ai.session.AIAssistantDailyBudget
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSession
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionContext
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionService
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionStep
import net.nemerosa.ontrack.graphql.DeletionPayload
import net.nemerosa.ontrack.graphql.payloads.PayloadInterface
import net.nemerosa.ontrack.graphql.payloads.PayloadUserError
import net.nemerosa.ontrack.graphql.payloads.toPayloadErrors
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import java.time.format.DateTimeFormatter

/**
 * Assistant sessions of the current user (`extension-ai.graphqls`).
 */
@Controller
class AIAssistantSessionController(
    private val aiAssistantSessionService: AIAssistantSessionService,
    private val agentActionService: AgentActionService,
) {

    @QueryMapping
    fun aiAssistantSession(@Argument id: String): AIAssistantSession? =
        aiAssistantSessionService.findSession(id)

    @QueryMapping
    fun aiAssistantSessions(
        @Argument context: AIAssistantSessionContextInput?,
        @Argument assistant: String?,
    ): List<AIAssistantSession> =
        aiAssistantSessionService.findSessions(context?.toContext(), assistant)

    @QueryMapping
    fun aiAssistantExpiredSession(@Argument context: AIAssistantSessionContextInput): Boolean =
        aiAssistantSessionService.hasExpiredSession(context.toContext())

    @QueryMapping
    fun aiAssistantDailyBudget(): AIAssistantDailyBudget =
        aiAssistantSessionService.getDailyBudget()

    @SchemaMapping
    fun resetsAt(budget: AIAssistantDailyBudget): String = budget.resetsAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

    @SchemaMapping
    fun steps(session: AIAssistantSession, @Argument since: Int?): List<AIAssistantSessionStep> =
        aiAssistantSessionService.getSteps(session.id, since)

    @SchemaMapping
    fun turns(session: AIAssistantSession): Int = session.lastTurn

    /**
     * One query per session: the sessions of a user are few, their retention deleting the idle ones.
     */
    @SchemaMapping
    fun title(session: AIAssistantSession): String? = aiAssistantSessionService.getTitle(session.id)

    @SchemaMapping
    fun created(session: AIAssistantSession): String = session.created.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

    @SchemaMapping
    fun lastActivity(session: AIAssistantSession): String = session.lastActivity.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

    /**
     * The action of a change of the session (#2311): the owner of a session is the one who asked for
     * its actions.
     */
    @SchemaMapping
    fun agentAction(step: AIAssistantSessionStep): GQLAgentAction? =
        step.actionId?.let { agentActionService.findRequestedAction(it) }?.let(GQLAgentAction::of)

    @SchemaMapping
    fun timestamp(step: AIAssistantSessionStep): String = step.timestamp.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

    @MutationMapping
    fun startAIAssistantSession(@Argument input: StartAIAssistantSessionInput): AIAssistantSessionPayload =
        payload {
            aiAssistantSessionService.startSession(
                assistant = input.assistant,
                model = input.model,
                context = input.context?.toContext(),
            )
        }

    @MutationMapping
    fun sendAIAssistantMessage(@Argument input: SendAIAssistantMessageInput): AIAssistantSessionPayload =
        payload {
            aiAssistantSessionService.sendMessage(input.sessionId, input.text, input.context?.toContext())
        }

    @MutationMapping
    fun deleteAIAssistantSession(@Argument input: DeleteAIAssistantSessionInput): DeletionPayload =
        try {
            aiAssistantSessionService.deleteSession(input.id)
            DeletionPayload()
        } catch (any: UserException) {
            DeletionPayload(any.toPayloadErrors())
        }

    private fun payload(code: () -> AIAssistantSession): AIAssistantSessionPayload =
        try {
            AIAssistantSessionPayload(session = code())
        } catch (any: UserException) {
            AIAssistantSessionPayload(any.toPayloadErrors())
        }
}

data class AIAssistantSessionContextInput(
    val type: String,
    val id: String,
) {
    fun toContext() = AIAssistantSessionContext(type = type, id = id)
}

data class StartAIAssistantSessionInput(
    val assistant: String,
    val model: String?,
    val context: AIAssistantSessionContextInput?,
)

data class SendAIAssistantMessageInput(
    val sessionId: String,
    val text: String,
    val context: AIAssistantSessionContextInput? = null,
)

data class DeleteAIAssistantSessionInput(
    val id: String,
)

class AIAssistantSessionPayload(
    errors: List<PayloadUserError>? = null,
    val session: AIAssistantSession? = null,
) : PayloadInterface(errors)
