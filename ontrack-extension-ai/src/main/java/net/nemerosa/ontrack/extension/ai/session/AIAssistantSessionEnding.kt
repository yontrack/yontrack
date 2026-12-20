package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.events.AIAssistantEvents
import net.nemerosa.ontrack.model.events.EventPostService
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/**
 * Deletes sessions and records their end: one [event][AIAssistantEvents.AI_ASSISTANT_SESSION_END]
 * per session, in the transaction of its deletion - so that a session ends once, and only once, of two
 * concurrent deletions.
 *
 * A session ends when it is deleted: by its owner, by the feature owning what it is about, or by the
 * retention. The deletion of the account of the owner deletes its sessions with no event: the account
 * is gone.
 *
 * No security check here: the callers check who may delete.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class AIAssistantSessionEnding(
    private val repository: AIAssistantSessionRepository,
    private val eventPostService: EventPostService,
) {

    /**
     * Deletes a session of an account.
     *
     * @return Whether there was one
     */
    fun deleteSession(accountId: Int, sessionId: String, reason: AIAssistantSessionEndReason): Boolean =
        repository.deleteSession(accountId, sessionId)
            ?.also { ended(it, reason) } != null

    /**
     * Deletes a session, whoever owns it.
     *
     * @return Whether there was one
     */
    fun deleteSessionById(sessionId: String, reason: AIAssistantSessionEndReason): Boolean =
        repository.deleteSessionById(sessionId)
            ?.also { ended(it, reason) } != null

    /**
     * Deletes the sessions about something, whoever owns them.
     *
     * @return Number of sessions deleted
     */
    fun deleteSessionsByContext(context: AIAssistantSessionContext, reason: AIAssistantSessionEndReason): Int =
        repository.deleteSessionsByContext(context)
            .onEach { ended(it, reason) }
            .size

    private fun ended(deleted: Pair<AIAssistantSession, String>, reason: AIAssistantSessionEndReason) {
        val (session, ownerName) = deleted
        eventPostService.post(
            AIAssistantEvents.sessionEnd(
                AIAssistantSessionEnd(
                    session = session,
                    ownerName = ownerName,
                    reason = reason,
                )
            )
        )
    }
}
