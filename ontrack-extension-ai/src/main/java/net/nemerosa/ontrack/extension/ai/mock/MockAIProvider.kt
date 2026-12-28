package net.nemerosa.ontrack.extension.ai.mock

import net.nemerosa.ontrack.extension.ai.provider.AIAssistantMessage
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIReply
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory

/**
 * Replays scripted replies.
 *
 * The reply to a call is the one whose index is the number of model replies
 * ([AIAssistantMessage]) already in the conversation: the first call of a conversation gets the
 * first reply, the call after a tool call gets the second one, and so on. The reply depends on the
 * conversation only, never on what this instance answered before, so that a conversation resumed on
 * another replica, or after a restart, gets the same replies (ADR 0021).
 *
 * The script is [one list of replies][MockAIScript.Single], for every conversation, or
 * [named lists][MockAIScript.Named], a conversation replaying the one its first message names with
 * a `[mock:<name>]` marker: an instance shared by several tests - the KDSL and UI test stack - gives
 * each of them its own script. A conversation without a marker replays the script named
 * [DEFAULT_SCRIPT], when there is one - the scripted conversation of the demo (#2309) - and is an
 * error otherwise.
 *
 * In the text of a reply, and in every string of the arguments of its tool calls, `{{input}}` is
 * replaced by the first message of the conversation, without its marker: what a test writes there -
 * the name of a project it created, say - reaches the tools.
 *
 * @property script The script
 */
class MockAIProvider(
    private val script: MockAIScript,
) : AIProvider {

    override val kind: String = MockAIProviderFactory.KIND

    override fun call(model: String, conversation: AIConversation): AIReply {
        val firstMessage = conversation.messages.filterIsInstance<AIUserMessage>().firstOrNull()?.text ?: ""
        val marker = MARKER.find(firstMessage)
        val replies = when (script) {
            is MockAIScript.Single -> script.replies
            is MockAIScript.Named -> {
                val name = marker?.groupValues?.get(1)
                    ?: DEFAULT_SCRIPT.takeIf { it in script.scripts }
                    ?: throw MockAIScriptNotFoundException.noMarker(script.scripts.keys)
                script.scripts[name]
                    ?: throw MockAIScriptNotFoundException.unknown(name, script.scripts.keys)
            }
        }
        val index = conversation.messages.count { it is AIAssistantMessage }
        val reply = replies.getOrNull(index)
            ?: throw MockAIScriptExhaustedException(replies.size, index)
        val input = (if (marker != null) firstMessage.removeRange(marker.range) else firstMessage).trim()
        return reply.withInput(input)
    }

    private fun AIReply.withInput(input: String): AIReply = copy(
        text = text?.replace(PLACEHOLDER, input),
        toolCalls = toolCalls.map { it.copy(arguments = it.arguments.withInput(input)) },
    )

    private fun JsonNode.withInput(input: String): JsonNode = when {
        isString -> JsonNodeFactory.instance.stringNode(asString().replace(PLACEHOLDER, input))
        isArray -> JsonNodeFactory.instance.arrayNode().apply {
            this@withInput.values().forEach { add(it.withInput(input)) }
        }

        isObject -> JsonNodeFactory.instance.objectNode().apply {
            this@withInput.properties().forEach { (name, value) -> set(name, value.withInput(input)) }
        }

        else -> this
    }

    companion object {
        /** Marker naming the script of a conversation, in its first message */
        val MARKER = Regex("""\[mock:([A-Za-z0-9_-]+)]""")

        /** Name of the script replayed by a conversation whose first message has no marker */
        const val DEFAULT_SCRIPT = "default"

        /** Replaced by the first message of the conversation, without its marker */
        const val PLACEHOLDER = "{{input}}"
    }
}

/**
 * Script of the [mock provider][MockAIProvider].
 */
sealed interface MockAIScript {

    /**
     * The same replies for every conversation.
     */
    data class Single(val replies: List<AIReply>) : MockAIScript

    /**
     * Replies by name, the first message of a conversation naming its own with `[mock:<name>]`.
     */
    data class Named(val scripts: Map<String, List<AIReply>>) : MockAIScript
}
