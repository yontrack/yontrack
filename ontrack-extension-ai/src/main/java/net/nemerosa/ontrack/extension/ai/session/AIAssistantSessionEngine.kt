package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIService
import net.nemerosa.ontrack.extension.ai.provider.AIAssistantMessage
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIMessage
import net.nemerosa.ontrack.extension.ai.provider.AIToolResultMessage
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import net.nemerosa.ontrack.model.security.SecurityService
import org.slf4j.LoggerFactory
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.io.InterruptedIOException
import java.nio.channels.ClosedByInterruptException
import javax.sql.DataSource

/**
 * Processes the pending turns of a session, as posted by [AIAssistantSessionQueueProcessor].
 *
 * Everything is read from the database, nothing is kept in memory (ADR 0021):
 *
 * - the turns of a session are processed under an advisory lock on the session, so that they never
 *   run concurrently, on any replica;
 * - under the lock, the pending turns are processed **oldest first**, whatever the message which
 *   triggered the processing: the order of the turns never depends on the order in which the
 *   messages are delivered;
 * - each step is stored as soon as it happens, in a transaction of its own;
 * - a turn is over once its last step is stored, in the same transaction: a message redelivered
 *   after that finds nothing to do, and one redelivered before it resumes the turn from its stored
 *   steps - a step is never stored twice.
 *
 * A turn runs as the owner of the session, as restored by the queue, narrowed to read-only
 * ([AIService.runTurn]).
 *
 * In this version, a turn is a single call to the model, with no tool: it is over once the reply
 * of the model is stored (#2250 adds the tools and the loop).
 */
@Component
class AIAssistantSessionEngine(
    private val aiService: AIService,
    private val securityService: SecurityService,
    private val definitionRegistry: AIAssistantDefinitionRegistry,
    private val repository: AIAssistantSessionRepository,
    private val dataSource: DataSource,
    transactionManager: PlatformTransactionManager,
) {

    private val logger = LoggerFactory.getLogger(AIAssistantSessionEngine::class.java)

    private val noTransaction = TransactionTemplate(transactionManager).apply {
        propagationBehavior = TransactionDefinition.PROPAGATION_NOT_SUPPORTED
    }

    /**
     * Processes every pending turn of a session, oldest first.
     *
     * @param sessionId ID of the session
     */
    fun processTurns(sessionId: String) {
        // Outside any transaction, so that each step is committed as soon as it is stored
        noTransaction.executeWithoutResult {
            withLock(sessionId) {
                while (processNextTurn(sessionId)) {
                    // Next turn
                }
            }
        }
    }

    /**
     * Processes the oldest pending turn of the session, if any.
     *
     * @return Whether a turn was processed
     */
    private fun processNextTurn(sessionId: String): Boolean {
        // Read after the lock is taken: the session may have changed, or be gone
        val session = repository.findSessionById(sessionId) ?: return false
        val turn = session.pendingTurn ?: return false
        // The messages are posted by the owner of the session only
        val accountId = securityService.currentUser?.account?.id()
        if (accountId != session.accountId) {
            logger.error("Turn $turn of the assistant session $sessionId is not processed: not run as its owner")
            return false
        }
        try {
            aiService.runTurn { client ->
                val definition = definitionRegistry.getDefinition(session.assistant)
                val steps = repository.findSteps(sessionId, upToTurn = turn)
                val conversation = AIConversation(
                    systemPrompt = definition.systemPrompt,
                    messages = toMessages(steps),
                )
                val reply = client.call(conversation, session.model)
                repository.addTurnStep(
                    sessionId = sessionId,
                    turn = turn,
                    kind = AIAssistantSessionStepKind.MODEL_REPLY,
                    time = Time.now(),
                    text = reply.text,
                    data = AIAssistantSessionStepData(toolCalls = reply.toolCalls),
                    usage = reply.usage,
                    // A single call to the model per turn: the tools and the loop come with #2250
                    completes = true,
                )
            }
        } catch (any: Exception) {
            if (isInterrupted(any)) {
                // Left for the redelivery of the message, which resumes the turn
                throw any
            }
            logger.info("Turn $turn of the assistant session $sessionId failed", any)
            repository.addTurnStep(
                sessionId = sessionId,
                turn = turn,
                kind = AIAssistantSessionStepKind.ERROR,
                time = Time.now(),
                text = errorMessage(any),
                completes = true,
            )
        }
        return true
    }

    /**
     * Messages sent to the model, from the stored steps. The errors are not sent.
     */
    private fun toMessages(steps: List<AIAssistantSessionStep>): List<AIMessage> =
        steps.mapNotNull { step ->
            when (step.kind) {
                AIAssistantSessionStepKind.USER_MESSAGE -> AIUserMessage(step.text ?: "")
                AIAssistantSessionStepKind.MODEL_REPLY -> AIAssistantMessage(text = step.text, toolCalls = step.toolCalls)
                AIAssistantSessionStepKind.TOOL_RESULTS -> AIToolResultMessage(step.toolResults)
                AIAssistantSessionStepKind.ERROR -> null
            }
        }

    /**
     * The messages of our own exceptions, and of the provider ones, are meant to be shown. Any
     * other is logged, and not stored.
     */
    private fun errorMessage(any: Exception): String =
        when (any) {
            is BaseException, is AccessDeniedException -> any.message ?: any::class.java.simpleName
            else -> "The turn failed on an unexpected error."
        }

    private fun isInterrupted(error: Throwable): Boolean =
        Thread.currentThread().isInterrupted ||
                generateSequence(error) { it.cause }.any {
                    it is InterruptedException || it is InterruptedIOException || it is ClosedByInterruptException
                }

    /**
     * Runs [code] while holding the advisory lock on the session, waiting for it if needed.
     *
     * The lock is held by a transaction of its own on a dedicated connection, so that it neither
     * joins nor holds the transactions of the steps.
     */
    private fun withLock(sessionId: String, code: () -> Unit) {
        dataSource.connection.use { connection ->
            val autoCommit = connection.autoCommit
            connection.autoCommit = false
            try {
                connection.prepareStatement("SELECT pg_advisory_xact_lock(?, hashtext(?))").use { statement ->
                    statement.setInt(1, LOCK_CLASS)
                    statement.setString(2, sessionId)
                    // pg_advisory_xact_lock returns void: the row is read and ignored
                    statement.executeQuery().close()
                }
                code()
            } finally {
                // Ending the transaction releases the lock
                try {
                    connection.rollback()
                } finally {
                    connection.autoCommit = autoCommit
                }
            }
        }
    }

    companion object {
        /**
         * First key of the advisory locks on the turns of an assistant session, the second being a
         * hash of the ID of the session: "AISE" in ASCII - next to the locks on the trails ("TRAI"),
         * on the blobs of the evidence ("EVID"), on the reconciliation of the jobs ("JOBS"), on the
         * processing of the auto-versioning orders ("AVQU", "AVMG"), on the startup ("STRT"), on
         * the re-indexation of the renamed entities ("SRNM") and on the assisted changes ("ASCH").
         * Two sessions with the same hash only wait for each other.
         */
        const val LOCK_CLASS: Int = 0x41495345
    }
}
