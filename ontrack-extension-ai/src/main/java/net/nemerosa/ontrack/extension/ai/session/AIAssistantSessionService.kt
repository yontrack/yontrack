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
     * @return The session, running
     * @throws AIAssistantSessionNotFoundException When the current user has no such session
     */
    fun sendMessage(sessionId: String, text: String): AIAssistantSession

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
     */
    fun findSessions(context: AIAssistantSessionContext? = null): List<AIAssistantSession>

    /**
     * Deletes a session of the current user, with its steps.
     *
     * @throws AIAssistantSessionNotFoundException When the current user has no such session
     */
    fun deleteSession(sessionId: String)
}
