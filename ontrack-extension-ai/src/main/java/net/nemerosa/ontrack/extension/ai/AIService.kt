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

}
