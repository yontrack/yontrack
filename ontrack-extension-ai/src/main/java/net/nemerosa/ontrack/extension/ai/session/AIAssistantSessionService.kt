package net.nemerosa.ontrack.extension.ai.session

/**
 * The assistant sessions of the current user.
 *
 * Every function checks first, in this order, that the assistant is enabled, that the licence allows
 * it, and that the current user holds
 * [AssistantUse][net.nemerosa.ontrack.extension.ai.security.AssistantUse]
 * ([AIService.checkUse][net.nemerosa.ontrack.extension.ai.AIService.checkUse]).
 *
 * A session is visible to its owner only: for anybody else, administrators included, it does not
 * exist.
 */
interface AIAssistantSessionService {

    /**
     * Starts a session for the current user. No turn yet: the first message is sent with
     * [sendMessage].
     *
     * The context is checked by the [definition][AIAssistantDefinition.checkContext]. For an
     * assistant having [one session per context][AIAssistantDefinition.oneSessionPerContext], the
     * session of the current user about [context], if any, is returned as it is: it is resumed.
     *
     * @param assistant ID of the [assistant definition][AIAssistantDefinition]
     * @param model Model to use, one of the allowed models - the default model when null
     * @param context What the session is about, if anything
     * @return The new session
     * @throws AIAssistantNotFoundException When there is no such assistant
     * @throws net.nemerosa.ontrack.extension.ai.AIModelNotAllowedException When the model is not allowed
     */
    fun startSession(
        assistant: String,
        model: String? = null,
        context: AIAssistantSessionContext? = null,
    ): AIAssistantSession

    /**
     * Sends a message: stores it as the first step of a new turn, marks the session as running,
     * and posts the turn to the queue once the transaction is committed. Returns at once: the client
     * polls the steps of the session.
     *
     * A message sent while a turn is processed is processed after it.
     *
     * @param sessionId ID of a session of the current user
     * @param text Message of the user
     * @param context What the message is about - the page the user is on, say - checked by the
     * [definition][AIAssistantDefinition.checkMessageContext], and stored with the message. For the
     * turn of the message, it replaces the context of the session.
     * @return The session, running
     * @throws AIAssistantSessionNotFoundException When the current user has no such session
     */
    fun sendMessage(sessionId: String, text: String, context: AIAssistantSessionContext? = null): AIAssistantSession

    /**
     * Gets a session of the current user, null when it does not exist or belongs to somebody else.
     */
    fun findSession(sessionId: String): AIAssistantSession?

    /**
     * Steps of a session of the current user, by turn, then by number.
     *
     * @param since Only the steps stored after the step of this number, for polling
     * @throws AIAssistantSessionNotFoundException When the current user has no such session
     */
    fun getSteps(sessionId: String, since: Int? = null): List<AIAssistantSessionStep>

    /**
     * Sessions of the current user, the most recently active first.
     *
     * @param context Only the sessions about this, when not null
     * @param assistant Only the sessions of this assistant, when not null
     */
    fun findSessions(
        context: AIAssistantSessionContext? = null,
        assistant: String? = null,
    ): List<AIAssistantSession>

    /**
     * Title of a session of the current user: its first message, cut ([AIAssistantSessionTitle]).
     * Null when it has no message yet, or when the current user has no such session.
     */
    fun getTitle(sessionId: String): String?

    /**
     * Deletes a session of the current user, with its steps, and records its end in the events
     * (`DELETED`). Its tokens stay in the daily budget of the user.
     *
     * @throws AIAssistantSessionNotFoundException When the current user has no such session
     */
    fun deleteSession(sessionId: String)

    /**
     * Daily token budget of the current user: what was used of it today, across all their sessions -
     * deleted ones included - and what remains.
     */
    fun getDailyBudget(): AIAssistantDailyBudget

    /**
     * Whether a session of the current user about [context] was deleted by the retention, having had
     * at least one turn, and no session has started about it since - so that the feature can say
     * that the previous conversation no longer exists (#2265). Forgotten once the context is closed,
     * and after the retention period.
     */
    fun hasExpiredSession(context: AIAssistantSessionContext): Boolean

    /**
     * For the feature owning what sessions are about: deletes the sessions about [context], whoever
     * owns them, with their steps, and records the end of each one in the events (`CLOSED`) - for
     * example, at the publication of the draft the sessions are about. Their tokens stay in the daily
     * budgets.
     *
     * The records of the [expired sessions][hasExpiredSession] about [context] are deleted too.
     *
     * Not exposed to the users, and with no check - neither of the availability of the assistant,
     * since its sessions are deleted even once it is disabled, nor of the owners: the caller is the
     * feature owning [context], and is responsible for who may close it.
     *
     * @param context What the sessions are about
     * @return Number of sessions deleted
     */
    fun closeSessions(context: AIAssistantSessionContext): Int
}
