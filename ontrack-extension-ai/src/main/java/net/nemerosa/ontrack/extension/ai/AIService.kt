package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIReply

/**
 * Entry point of the AI assistant: every use of a model goes through here.
 *
 * Every call checks, again, that the assistant is enabled and that the licence allows it - nothing
 * is cached.
 */
interface AIService {

    /**
     * Whether the assistant is available to the current user, and with which models.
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
     * @throws AIModelNotAllowedException When the model is not one of the allowed ones
     */
    fun call(conversation: AIConversation, model: String? = null): AIReply

}
