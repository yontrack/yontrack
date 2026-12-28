package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.AIModelClient
import net.nemerosa.ontrack.extension.ai.AIService
import net.nemerosa.ontrack.extension.ai.agent.AgentActionContext
import net.nemerosa.ontrack.extension.ai.agent.AgentActionResult
import net.nemerosa.ontrack.extension.ai.agent.AgentActionService
import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteMode
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeService
import net.nemerosa.ontrack.extension.ai.metrics.AIAssistantMeters
import net.nemerosa.ontrack.extension.ai.metrics.AIAssistantMetricsSource
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.provider.AIToolResult
import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.extension.ai.tool.AIToolRegistry
import net.nemerosa.ontrack.extension.ai.tool.AIWriteToolRegistry
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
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
 * A turn is a loop driven by the engine, one call to the model per iteration ([runLoop]): the tools
 * the model calls are run, and their results fed back, until the model answers without a tool call.
 * The caps ([AIAssistantCaps]) are checked in that loop, from what is stored: before each tool call,
 * and before each call to the model. A cap reached ends the turn with a
 * [CAP_REACHED][AIAssistantSessionStepKind.CAP_REACHED] step.
 *
 * An assistant with [write tools][AIAssistantDefinition.writeTools] (#2311) is offered them when the
 * effective write mode of the owner on its [channel][AIAssistantDefinition.writeChannel], resolved at
 * the start of the turn, allows writes - and its preamble says so. A write call always goes through
 * the [agent-action service][AgentActionService], as the owner **not** narrowed to read-only, which
 * resolves the mode again: in `auto`, the write runs and its result is fed back as any other; in
 * `confirm`, the turn ends on a [PENDING_ACTION][AIAssistantSessionStepKind.PENDING_ACTION] step, and
 * the decision of the user starts a follow-up turn ([AIAssistantActionOutcomes]).
 *
 * See `doc/dev-guide/backend/ai-engine.md`.
 */
@Component
class AIAssistantSessionEngine(
    private val aiService: AIService,
    private val securityService: SecurityService,
    private val definitionRegistry: AIAssistantDefinitionRegistry,
    private val toolRegistry: AIToolRegistry,
    private val writeToolRegistry: AIWriteToolRegistry,
    private val toolExecutor: AIToolExecutor,
    private val agentActionService: AgentActionService,
    private val writeModeService: AgentWriteModeService,
    private val ontrackConfigProperties: OntrackConfigProperties,
    private val repository: AIAssistantSessionRepository,
    private val config: AIConfigProperties,
    private val meters: AIAssistantMeters,
    private val usage: AIAssistantUsage,
    private val dataSource: DataSource,
    transactionManager: PlatformTransactionManager,
) {

    private val logger = LoggerFactory.getLogger(AIAssistantSessionEngine::class.java)

    private val caps = AIAssistantCaps(config)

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
            val definition = definitionRegistry.getDefinition(session.assistant)
            // Resolved as the owner, before the turn narrows it to read-only
            val writes = turnWrites(definition)
            aiService.runTurn { client ->
                runLoop(session, turn, client, definition, writes)
            }
        } catch (any: Exception) {
            if (isInterrupted(any)) {
                // Left for the redelivery of the message, which resumes the turn
                throw any
            }
            logger.info("Turn $turn of the assistant session $sessionId failed", any)
            val stored = repository.addTurnStep(
                sessionId = sessionId,
                turn = turn,
                kind = AIAssistantSessionStepKind.ERROR,
                time = Time.now(),
                text = errorMessage(any),
                completes = true,
            )
            if (stored) {
                val source = metricsSource(session)
                meters.failure(source)
                meters.turn(source)
            }
        }
        return true
    }

    /**
     * The turn loop: one call to the model per iteration, until it answers without calling a tool.
     *
     * Each iteration reads what is stored, and does the next thing to do:
     *
     * - when the last model reply of the turn has tool calls without a result, runs them, storing
     *   the result of each one as soon as it is there;
     * - else, calls the model, and stores its reply - which ends the turn when it calls no tool.
     *
     * So a turn resumed from its stored steps - a redelivered message - carries on where it stopped:
     * no step is stored twice, no tool is run again once its result is stored.
     *
     * Runs as the owner of the session narrowed to read-only ([AIService.runTurn]): so do the tools.
     */
    private fun runLoop(
        session: AIAssistantSession,
        turn: Int,
        client: AIModelClient,
        definition: AIAssistantDefinition,
        writes: TurnWrites?,
    ) {
        val source = metricsSource(session)
        while (true) {
            val steps = repository.findSteps(session.id, upToTurn = turn)
            val turnSteps = steps.filter { it.turn == turn }
            val pendingCalls = AIAssistantSessionMessages.pendingToolCalls(turnSteps)
            if (pendingCalls.isNotEmpty()) {
                // One call per iteration, so that the cap is checked against what is stored
                val call = pendingCalls.first()
                val cap = caps.beforeToolCall(turnSteps)
                if (cap != null) {
                    capReached(session, turn, cap, source)
                    return
                }
                if (writes != null && call.name in definition.writeTools) {
                    val over = runWrite(session, turn, definition, writes, call, source)
                    if (over) {
                        return
                    }
                    continue
                }
                val result = toolExecutor.execute(definition, call, session.id)
                val stored = repository.addTurnStep(
                    sessionId = session.id,
                    turn = turn,
                    kind = AIAssistantSessionStepKind.TOOL_RESULTS,
                    time = Time.now(),
                    text = null,
                    data = AIAssistantSessionStepData(toolResults = listOf(result)),
                    completes = false,
                )
                if (!stored) {
                    // The session is gone, or the turn is over
                    return
                }
                meters.toolCall(source)
            } else {
                val cap = caps.beforeModelCall(turn, turnSteps, usage.dailyBudget(session.accountId))
                if (cap != null) {
                    capReached(session, turn, cap, source)
                    return
                }
                val canWrite = writes?.mode?.writes == true
                val conversation = AIConversation(
                    systemPrompt = systemPrompt(definition, turnContext(session, turnSteps), canWrite),
                    messages = AIAssistantSessionMessages.toMessages(steps),
                    tools = toolRegistry.getDeclarations(definition.tools) +
                            if (canWrite) writeToolRegistry.getDeclarations(definition.writeTools) else emptyList(),
                    outputSchema = definition.outputSchema,
                )
                val reply = client.call(conversation, session.model)
                val completes = reply.toolCalls.isEmpty()
                val stored = repository.addTurnStep(
                    sessionId = session.id,
                    turn = turn,
                    kind = AIAssistantSessionStepKind.MODEL_REPLY,
                    time = Time.now(),
                    text = if (definition.outputSchema == null) {
                        AIAssistantGuardrails.cutReply(reply.text, config.maxReplyLength)
                    } else {
                        reply.text
                    },
                    data = AIAssistantSessionStepData(toolCalls = reply.toolCalls),
                    usage = reply.usage,
                    usageRecord = AIAssistantUsageRecord(
                        accountId = session.accountId,
                        sessionId = session.id,
                        assistant = session.assistant,
                        provider = source.provider,
                        model = session.model,
                    ),
                    completes = completes,
                )
                // The tokens were spent, the reply being stored or not
                meters.tokens(source, reply.usage.inputTokens, reply.usage.outputTokens)
                if (completes && stored) {
                    meters.turn(source)
                }
                if (completes || !stored) {
                    return
                }
            }
        }
    }

    /**
     * What a turn of an assistant with write tools may do: the effective mode of the owner on the
     * channel at the start of the turn, and a way back to the owner not narrowed to read-only - null
     * for an assistant which never writes.
     */
    private class TurnWrites(
        val channel: AgentChannel,
        val mode: AgentWriteMode,
        val asOwner: (() -> AgentActionResult) -> AgentActionResult,
    )

    private fun turnWrites(definition: AIAssistantDefinition): TurnWrites? {
        val channel = definition.writeChannel ?: return null
        return TurnWrites(
            channel = channel,
            mode = writeModeService.getEffectiveMode(channel),
            // Created here, to carry the security context of the owner as it is before the narrowing
            asOwner = securityService.runner { code: () -> AgentActionResult -> code() },
        )
    }

    /**
     * Runs a write call of the model through the agent-action service, as the owner not narrowed, and
     * stores its result. In `confirm`, ends the turn on a pending action.
     *
     * @return Whether the turn is over
     */
    private fun runWrite(
        session: AIAssistantSession,
        turn: Int,
        definition: AIAssistantDefinition,
        writes: TurnWrites,
        call: AIToolCall,
        source: AIAssistantMetricsSource,
    ): Boolean {
        val link = definition.sessionPath(session.id)?.let { "${ontrackConfigProperties.url.trimEnd('/')}$it" }
        val result = writes.asOwner {
            agentActionService.run(
                channel = writes.channel,
                tool = call.name,
                arguments = call.arguments,
                context = AgentActionContext(agentSession = session.id, agentSessionLink = link),
            )
        }
        val content = if (result.pending) {
            pendingContent(result)
        } else {
            when (val outcome = result.outcome) {
                is AIToolOutcome.Success -> outcome.result.toString()
                is AIToolOutcome.Failure -> mapOf("error" to outcome.message).asJson().toString()
            }
        }
        val stored = repository.addTurnStep(
            sessionId = session.id,
            turn = turn,
            kind = AIAssistantSessionStepKind.TOOL_RESULTS,
            time = Time.now(),
            text = null,
            data = AIAssistantSessionStepData(
                toolResults = listOf(
                    AIToolResult(
                        toolCallId = call.id,
                        name = call.name,
                        content = AIToolExecutor.truncate(content, config.toolResultMaxSize),
                    )
                ),
                // The card of the action, for a write run at once - a pending one has its own step
                actionId = result.actionId.takeIf { !result.pending },
            ),
            completes = false,
        )
        if (!stored) {
            return true
        }
        meters.toolCall(source)
        if (result.pending) {
            // The turn waits for the user: the other calls of the reply are not run
            val ended = repository.addTurnStep(
                sessionId = session.id,
                turn = turn,
                kind = AIAssistantSessionStepKind.PENDING_ACTION,
                time = Time.now(),
                text = result.pendingAction?.summary,
                data = AIAssistantSessionStepData(actionId = result.actionId),
                completes = true,
            )
            if (ended) {
                meters.turn(source)
            }
            return true
        }
        return false
    }

    /**
     * What the model is told of a write waiting for the approval of the user, in the conversation
     */
    private fun pendingContent(result: AgentActionResult): String {
        val pending = result.pendingAction
        return mapOf(
            "status" to "pending",
            "id" to pending?.id,
            "summary" to pending?.summary,
            "expiresAt" to pending?.expiresAt,
            "instructions" to PENDING_INSTRUCTIONS,
        ).asJson().toString()
    }

    /**
     * Ends the turn on a cap, with a step saying which one.
     */
    private fun capReached(session: AIAssistantSession, turn: Int, cap: AIAssistantCap, source: AIAssistantMetricsSource) {
        val stored = repository.addTurnStep(
            sessionId = session.id,
            turn = turn,
            kind = AIAssistantSessionStepKind.CAP_REACHED,
            time = Time.now(),
            text = caps.message(cap, usage.dailyBudget(session.accountId)),
            data = AIAssistantSessionStepData(cap = cap),
            completes = true,
        )
        if (stored) {
            meters.capReached(source, cap)
            meters.turn(source)
        }
    }

    private fun metricsSource(session: AIAssistantSession) = AIAssistantMetricsSource.of(session, config.provider)

    /**
     * Context of a turn: the one its message was sent with, else the one of the session (#2309).
     */
    private fun turnContext(session: AIAssistantSession, turnSteps: List<AIAssistantSessionStep>): AIAssistantSessionContext? =
        turnSteps.firstOrNull { it.kind == AIAssistantSessionStepKind.USER_MESSAGE }?.context
            ?: session.context

    /**
     * Preamble of the engine, system prompt of the assistant, then what it says about the context
     * of the turn ([AIAssistantGuardrails]).
     */
    private fun systemPrompt(definition: AIAssistantDefinition, context: AIAssistantSessionContext?, writes: Boolean): String =
        AIAssistantGuardrails.systemPrompt(definition, context?.let { definition.contextPrompt(it) }, writes)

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
         * What the model is told of a write waiting for the approval of the user (#2311)
         */
        const val PENDING_INSTRUCTIONS = "This change was not made: it waits for the approval of the user, on a " +
                "card in this conversation. Your turn ends here, and you will be told its outcome. You cannot " +
                "approve it yourself."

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
