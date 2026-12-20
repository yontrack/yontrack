package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIReply

/**
 * Entry point of the AI assistant: every use of a model goes through here.
 *
 * Every call checks, again and in this order, that the assistant is enabled, that the licence
 * allows it, and that the current user holds
 * [AssistantUse][net.nemerosa.ontrack.extension.ai.security.AssistantUse] - nothing is cached.
 */
interface AIService {

    /**
     * Whether the assistant is available to the current user, and with which models: enabled,
     * licensed, and the user holds [AssistantUse][net.nemerosa.ontrack.extension.ai.security.AssistantUse].
     */
    fun getAvailability(): AIAssistantAvailability

    /**
     * Sends a conversation to the model and returns its reply: one step, the tools it calls are not
     * run.
     *
     * @param conversation Conversation to send
     * @param model Model to call, one of the allowed models. The default model when null.
     * @return Reply of the model
     * @throws AIDisabledException When the assistant is not enabled
     * @throws net.nemerosa.ontrack.extension.license.control.LicenseFeatureException When the licence does not allow it
     * @throws org.springframework.security.access.AccessDeniedException When the user does not hold
     * [AssistantUse][net.nemerosa.ontrack.extension.ai.security.AssistantUse] - an
     * [agent][net.nemerosa.ontrack.model.security.AgentPolicyException] or a
     * [read-only token][net.nemerosa.ontrack.model.security.ReadOnlyTokenException] never does
     * @throws AIModelNotAllowedException When the model is not one of the allowed ones
     */
    fun call(conversation: AIConversation, model: String? = null): AIReply

    /**
     * Checks that the current user may use the assistant: enabled, licensed, and the user holds
     * [AssistantUse][net.nemerosa.ontrack.extension.ai.security.AssistantUse], in this order.
     *
     * @throws AIDisabledException When the assistant is not enabled
     * @throws net.nemerosa.ontrack.extension.license.control.LicenseFeatureException When the licence does not allow it
     * @throws org.springframework.security.access.AccessDeniedException When the user does not hold
     * [AssistantUse][net.nemerosa.ontrack.extension.ai.security.AssistantUse]
     */
    fun checkUse()

    /**
     * Model to use when a user asks for [model]: the default model when null or blank.
     *
     * @throws AIModelNotAllowedException When the model is not one of the allowed ones
     */
    fun resolveModel(model: String?): String

    /**
     * Runs one turn of an assistant session: checks, as the current user, that it may use the
     * assistant ([checkUse]), then runs [code] as that user, narrowed to read-only
     * ([SecurityService.asReadOnly][net.nemerosa.ontrack.model.security.SecurityService.asReadOnly]).
     *
     * A read-only user does not hold
     * [AssistantUse][net.nemerosa.ontrack.extension.ai.security.AssistantUse]: the model is called
     * through the [AIModelClient] given to [code], which checks the model but not the function again.
     *
     * @param code Code of the turn, given the client of the model
     * @return What [code] returns
     */
    fun <T> runTurn(code: (client: AIModelClient) -> T): T

}

/**
 * Calls the model within a [turn][AIService.runTurn].
 */
fun interface AIModelClient {

    /**
     * Sends a conversation to the model and returns its reply: one step.
     *
     * @param conversation Conversation to send
     * @param model Model to call, one of the allowed models
     * @throws AIModelNotAllowedException When the model is not one of the allowed ones
     */
    fun call(conversation: AIConversation, model: String): AIReply
}
