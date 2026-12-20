package net.nemerosa.ontrack.extension.ai.mock

import net.nemerosa.ontrack.extension.ai.provider.AIAssistantMessage
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIReply

/**
 * Replays scripted replies.
 *
 * The reply to a call is the one whose index is the number of model replies
 * ([AIAssistantMessage]) already in the conversation: the first call of a conversation gets the
 * first reply, the call after a tool call gets the second one, and so on. The reply depends on the
 * conversation only, never on what this instance answered before, so that a conversation resumed on
 * another replica, or after a restart, gets the same replies (ADR 0021).
 *
 * @property replies The script
 */
class MockAIProvider(
    private val replies: List<AIReply>,
) : AIProvider {

    override val kind: String = MockAIProviderFactory.KIND

    override fun call(model: String, conversation: AIConversation): AIReply {
        val index = conversation.messages.count { it is AIAssistantMessage }
        return replies.getOrNull(index)
            ?: throw MockAIScriptExhaustedException(replies.size, index)
    }
}
