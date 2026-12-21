package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.events.AIAssistantEvents
import net.nemerosa.ontrack.model.events.EventPostService
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * Deletes sessions and records their end: one [event][AIAssistantEvents.AI_ASSISTANT_SESSION_END]
 * per session, in the transaction of its deletion - so that a session ends once, and only once, of two
 * concurrent deletions.
 *
 * A session ends when it is deleted: by its owner, by the feature owning what it is about, or by the
 * retention. The deletion of the account of the owner deletes its sessions with no event: the account
 * is gone.
 *
 * The expiry of a session about a context, having had a turn, is recorded for its owner (#2265).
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
     * @param time When it ends - when the retention runs, for an expiry
     * @return Whether there was one
     */
    fun deleteSessionById(sessionId: String, reason: AIAssistantSessionEndReason, time: LocalDateTime = Time.now()): Boolean =
        repository.deleteSessionById(sessionId)
            ?.also { ended(it, reason, time) } != null

    /**
     * Deletes the sessions about something, whoever owns them.
     *
     * @return Number of sessions deleted
     */
    fun deleteSessionsByContext(context: AIAssistantSessionContext, reason: AIAssistantSessionEndReason): Int =
        repository.deleteSessionsByContext(context)
            .onEach { ended(it, reason) }
            .size

    private fun ended(deleted: Pair<AIAssistantSession, String>, reason: AIAssistantSessionEndReason, time: LocalDateTime = Time.now()) {
        val (session, ownerName) = deleted
        // The feature can then say that the conversation about its context no longer exists (#2265)
        val context = session.context
        if (reason == AIAssistantSessionEndReason.EXPIRED && context != null && session.lastTurn > 0) {
            repository.recordExpiredSession(session.accountId, context, time)
        }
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
