package net.nemerosa.ontrack.extension.ai.provider

/**
 * Connection to a model, of one provider kind: our own interface, with Spring AI behind it
 * (ADR 0025).
 *
 * One call is exactly one step of a conversation: the model's tool calls are returned, never
 * executed. Running the tools and looping belongs to the engine, which stores each step.
 *
 * There is one provider per instance, built from `ontrack.config.extension.ai.*` at startup by
 * its [AIProviderFactory], and none at all when the assistant is not enabled. Callers go through
 * [net.nemerosa.ontrack.extension.ai.AIService], which checks the configuration and the licence on
 * every call, never this interface directly.
 */
interface AIProvider {

    /**
     * Kind of the provider, as set by `ontrack.config.extension.ai.provider`.
     */
    val kind: String

    /**
     * Sends a conversation to a model and returns its reply.
     *
     * @param model Model to call, one of the allowed models
     * @param conversation Conversation to send
     * @return Reply of the model, with the token usage of this call
     * @throws AIProviderException When the call fails: one subclass per kind of failure
     * (authentication, rate limit, unknown model, timeout, any other), with no secret in its message
     */
    fun call(model: String, conversation: AIConversation): AIReply

}
