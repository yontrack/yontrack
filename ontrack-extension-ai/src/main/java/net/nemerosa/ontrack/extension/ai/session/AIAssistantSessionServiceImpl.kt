package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.AIService
import net.nemerosa.ontrack.extension.queue.dispatching.QueuePostCommitDispatcher
import net.nemerosa.ontrack.model.exceptions.InputException
import net.nemerosa.ontrack.model.exceptions.NotFoundException
import net.nemerosa.ontrack.model.security.SecurityService
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.*

@Service
@Transactional
class AIAssistantSessionServiceImpl(
    private val aiService: AIService,
    private val securityService: SecurityService,
    private val definitionRegistry: AIAssistantDefinitionRegistry,
    private val repository: AIAssistantSessionRepository,
    private val queuePostCommitDispatcher: QueuePostCommitDispatcher,
    private val queueProcessor: AIAssistantSessionQueueProcessor,
    private val ending: AIAssistantSessionEnding,
    private val usage: AIAssistantUsage,
    private val config: AIConfigProperties,
) : AIAssistantSessionService {

    override fun startSession(
        assistant: String,
        model: String?,
        context: AIAssistantSessionContext?,
    ): AIAssistantSession {
        aiService.checkUse()
        val accountId = currentAccountId()
        val definition = definitionRegistry.getDefinition(assistant)
        val actualModel = aiService.resolveModel(model)
        if (context != null) {
            validateContext(context)
            // A conversation starts about the context: its previous one expiring is no longer news
            repository.deleteExpiredSession(accountId, context)
            if (definition.oneSessionPerContext) {
                repository.lockContext(accountId, definition.id, context)
                val existing = repository.findSessions(accountId, context).firstOrNull { it.assistant == definition.id }
                if (existing != null) {
                    return existing
                }
            }
        }
        definition.checkContext(context)
        val time = Time.now()
        val session = AIAssistantSession(
            id = UUID.randomUUID().toString(),
            accountId = accountId,
            assistant = definition.id,
            model = actualModel,
            state = AIAssistantSessionState.IDLE,
            created = time,
            lastActivity = time,
            inputTokens = 0,
            outputTokens = 0,
            context = context,
            lastTurn = 0,
            completedTurn = 0,
            lastStep = 0,
        )
        repository.createSession(session)
        return session
    }

    override fun sendMessage(sessionId: String, text: String, context: AIAssistantSessionContext?): AIAssistantSession {
        aiService.checkUse()
        val accountId = currentAccountId()
        if (text.isBlank()) {
            throw AIAssistantSessionInputException("The message must not be blank.")
        }
        // Refused before anything is stored: a stored message would be sent to the model in every later turn
        if (text.length > config.maxMessageLength) {
            throw AIAssistantSessionInputException("A message is limited to ${config.maxMessageLength} characters.")
        }
        val existing = repository.findSession(accountId, sessionId) ?: throw AIAssistantSessionNotFoundException(sessionId)
        if (context != null) {
            validateContext(context)
            definitionRegistry.getDefinition(existing.assistant).checkMessageContext(context)
        }
        val session = repository.addUserMessage(sessionId, text, Time.now(), context)
            ?: throw AIAssistantSessionNotFoundException(sessionId)
        // Processed as the current user, once the message is committed
        queuePostCommitDispatcher.dispatchAfterCommit(
            queueProcessor,
            AIAssistantSessionQueuePayload(sessionId = sessionId),
        )
        return session
    }

    @Transactional(readOnly = true)
    override fun findSession(sessionId: String): AIAssistantSession? {
        aiService.checkUse()
        return repository.findSession(currentAccountId(), sessionId)
    }

    @Transactional(readOnly = true)
    override fun getSteps(sessionId: String, since: Int?): List<AIAssistantSessionStep> {
        aiService.checkUse()
        repository.findSession(currentAccountId(), sessionId) ?: throw AIAssistantSessionNotFoundException(sessionId)
        return repository.findSteps(sessionId, since = since)
    }

    @Transactional(readOnly = true)
    override fun findSessions(context: AIAssistantSessionContext?, assistant: String?): List<AIAssistantSession> {
        aiService.checkUse()
        return repository.findSessions(currentAccountId(), context, assistant)
    }

    @Transactional(readOnly = true)
    override fun getTitle(sessionId: String): String? {
        aiService.checkUse()
        return AIAssistantSessionTitle.of(repository.findFirstMessage(currentAccountId(), sessionId))
    }

    override fun deleteSession(sessionId: String) {
        aiService.checkUse()
        if (!ending.deleteSession(currentAccountId(), sessionId, AIAssistantSessionEndReason.DELETED)) {
            throw AIAssistantSessionNotFoundException(sessionId)
        }
    }

    @Transactional(readOnly = true)
    override fun getDailyBudget(): AIAssistantDailyBudget {
        aiService.checkUse()
        return usage.dailyBudget(currentAccountId())
    }

    @Transactional(readOnly = true)
    override fun hasExpiredSession(context: AIAssistantSessionContext): Boolean {
        aiService.checkUse()
        return repository.hasExpiredSession(currentAccountId(), context)
    }

    override fun closeSessions(context: AIAssistantSessionContext): Int {
        repository.deleteExpiredSessionsByContext(context)
        return ending.deleteSessionsByContext(context, AIAssistantSessionEndReason.CLOSED)
    }

    private fun currentAccountId(): Int =
        securityService.currentUser?.account?.id()
            ?: throw AccessDeniedException("An assistant session belongs to an account.")

    private fun validateContext(context: AIAssistantSessionContext) {
        if (context.type.isBlank() || context.id.isBlank()) {
            throw AIAssistantSessionInputException("The type and the ID of the context of a session must not be blank.")
        }
        if (context.type.length > 100 || context.id.length > 200) {
            throw AIAssistantSessionInputException("The type of the context of a session is at most 100 characters, its ID at most 200.")
        }
    }
}

/**
 * The current user has no session with this ID - it may exist, and belong to somebody else.
 */
class AIAssistantSessionNotFoundException(id: String) : NotFoundException(
    "No assistant session found with ID $id."
)

/**
 * Invalid input for a session.
 */
class AIAssistantSessionInputException(message: String) : InputException(message)
