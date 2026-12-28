package net.nemerosa.ontrack.kdsl.spec.extension.ai

import com.apollographql.apollo.api.Optional
import net.nemerosa.ontrack.kdsl.connector.Connected
import net.nemerosa.ontrack.kdsl.connector.Connector
import net.nemerosa.ontrack.kdsl.connector.graphql.GraphQLMissingDataException
import net.nemerosa.ontrack.kdsl.connector.graphql.convert
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.AIAssistantAvailabilityQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.AIAssistantDailyBudgetQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.AIAssistantSessionByIdQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.AIAssistantSessionsQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.DeleteAIAssistantSessionMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.SendAIAssistantMessageMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.StartAIAssistantSessionMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantSessionContextInput
import net.nemerosa.ontrack.kdsl.connector.graphqlConnector
import net.nemerosa.ontrack.kdsl.spec.Ontrack

/**
 * The AI assistant, as the current user sees it: its availability, their daily budget and their
 * sessions.
 *
 * Internal to the tests: the KDSL is no public API (ADR 0018).
 */
class AIAssistantMgt(connector: Connector) : Connected(connector) {

    /**
     * Whether the assistant is available to the current user, and with which models.
     */
    fun availability(): AIAssistantAvailability =
        graphqlConnector.query(AIAssistantAvailabilityQuery())?.aiAssistant
            ?.let {
                AIAssistantAvailability(
                    available = it.available,
                    models = it.models,
                    defaultModel = it.defaultModel,
                )
            }
            ?: throw GraphQLMissingDataException("Did not get back the availability of the assistant")

    /**
     * Daily token budget of the current user. Refused when the assistant is not available to them.
     */
    fun dailyBudget(): AIAssistantDailyBudget =
        graphqlConnector.query(AIAssistantDailyBudgetQuery())?.aiAssistantDailyBudget
            ?.let {
                AIAssistantDailyBudget(
                    budget = it.budget,
                    used = it.used,
                    remaining = it.remaining,
                    exhausted = it.exhausted,
                    resetsAt = it.resetsAt,
                )
            }
            ?: throw GraphQLMissingDataException("Did not get back the daily budget")

    /**
     * Starts a session, with no turn yet.
     *
     * @param assistant ID of the assistant
     * @param model One of the models of the [availability], the default one when `null`
     * @param context What the session is about, if anything
     */
    fun startSession(
        assistant: String,
        model: String? = null,
        context: AIAssistantSessionContext? = null,
    ): AIAssistantSession =
        graphqlConnector.mutate(
            StartAIAssistantSessionMutation(
                assistant = assistant,
                model = Optional.presentIfNotNull(model),
                context = Optional.presentIfNotNull(context?.toInput()),
            )
        ) { it?.startAIAssistantSession?.payloadInterfaceUserErrors?.convert() }
            ?.startAIAssistantSession?.session?.aIAssistantSessionFragment
            ?.toSession(connector)
            ?: throw GraphQLMissingDataException("Did not get back the started session")

    /**
     * A session of the current user, `null` when it does not exist or belongs to somebody else.
     */
    fun findSession(id: String): AIAssistantSession? =
        graphqlConnector.query(AIAssistantSessionByIdQuery(id))
            ?.aiAssistantSession?.aIAssistantSessionFragment
            ?.toSession(connector)

    /**
     * Sessions of the current user, the most recently active first.
     *
     * @param context Only the sessions about this
     * @param assistant Only the sessions of this assistant
     */
    fun sessions(context: AIAssistantSessionContext? = null, assistant: String? = null): List<AIAssistantSession> =
        graphqlConnector.query(
            AIAssistantSessionsQuery(
                context = Optional.presentIfNotNull(context?.toInput()),
                assistant = Optional.presentIfNotNull(assistant),
            )
        )
            ?.aiAssistantSessions
            ?.map { it.aIAssistantSessionFragment.toSession(connector) }
            ?: emptyList()

    /**
     * Sends a message to a session of the current user: a new turn, processed in the background.
     * Returns at once, with the session running.
     *
     * @param context What the message is about - the page the user is on, for the chat
     */
    fun sendMessage(sessionId: String, text: String, context: AIAssistantSessionContext? = null): AIAssistantSession =
        graphqlConnector.mutate(
            SendAIAssistantMessageMutation(
                sessionId = sessionId,
                text = text,
                context = Optional.presentIfNotNull(context?.toInput()),
            )
        ) { it?.sendAIAssistantMessage?.payloadInterfaceUserErrors?.convert() }
            ?.sendAIAssistantMessage?.session?.aIAssistantSessionFragment
            ?.toSession(connector)
            ?: throw GraphQLMissingDataException("Did not get back the session $sessionId")

    /**
     * Deletes a session of the current user, with its steps. Its tokens stay in the daily budget
     * of its owner.
     */
    fun deleteSession(id: String) {
        graphqlConnector.mutate(
            DeleteAIAssistantSessionMutation(id)
        ) { it?.deleteAIAssistantSession?.payloadInterfaceUserErrors?.convert() }
    }

    private fun AIAssistantSessionContext.toInput() = AIAssistantSessionContextInput(type = type, id = id)
}

/**
 * The AI assistant, as the user of this client sees it.
 */
val Ontrack.aiAssistant: AIAssistantMgt get() = AIAssistantMgt(connector)
