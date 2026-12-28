package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.agent.AgentAction
import net.nemerosa.ontrack.extension.ai.agent.AgentActionDecisionListener
import net.nemerosa.ontrack.extension.ai.agent.AgentActionRecord
import net.nemerosa.ontrack.extension.ai.agent.AgentActionStatus
import net.nemerosa.ontrack.extension.queue.dispatching.QueuePostCommitDispatcher
import org.springframework.stereotype.Component

/**
 * The outcome of a pending write of an assistant session (#2311): once its user decides it - on its
 * card in the conversation, or on the page of the agent actions - the outcome is stored as the first
 * step of a new turn of the session ([ACTION_OUTCOME][AIAssistantSessionStepKind.ACTION_OUTCOME]),
 * which is then processed as any other turn: the model reacts to it, within the usual caps and
 * budget. An action which expires starts no turn.
 *
 * An action belongs to a session when it was asked for on the
 * [write channel][AIAssistantDefinition.writeChannel] of its assistant, by its owner, and names it as
 * its agent session. A session deleted meanwhile gets nothing.
 */
@Component
class AIAssistantActionOutcomes(
    private val repository: AIAssistantSessionRepository,
    private val definitionRegistry: AIAssistantDefinitionRegistry,
    private val queuePostCommitDispatcher: QueuePostCommitDispatcher,
    private val queueProcessor: AIAssistantSessionQueueProcessor,
) : AgentActionDecisionListener {

    override fun onDecided(record: AgentActionRecord) {
        val action = record.action
        val sessionId = action.agentSession ?: return
        val session = repository.findSessionById(sessionId) ?: return
        if (session.accountId != action.accountId) return
        val definition = definitionRegistry.getDefinition(session.assistant)
        if (definition.writeChannel != action.channel) return
        val text = outcomeText(action) ?: return
        repository.addActionOutcome(sessionId, action.id, text, Time.now()) ?: return
        // Processed as the user who decided - the owner of the session - once the step is committed
        queuePostCommitDispatcher.dispatchAfterCommit(
            queueProcessor,
            AIAssistantSessionQueuePayload(sessionId = sessionId),
        )
    }

    companion object {

        /**
         * What the model is told of the outcome of a write it asked for, null for an action which is
         * not over
         */
        fun outcomeText(action: AgentAction): String? {
            val change = "the change `${action.tool}` you asked for (${action.summary})"
            return when (action.status) {
                AgentActionStatus.EXECUTED ->
                    "[Yontrack] The user approved $change, and Yontrack made it. Its result: ${action.result ?: "none"}"

                AgentActionStatus.FAILED ->
                    "[Yontrack] The user approved $change, but it failed: ${action.error ?: "no reason given"}. Nothing was changed."

                AgentActionStatus.REJECTED ->
                    "[Yontrack] The user declined $change: it was not made."

                else -> null
            }
        }
    }
}
