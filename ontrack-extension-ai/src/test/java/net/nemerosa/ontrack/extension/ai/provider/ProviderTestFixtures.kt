package net.nemerosa.ontrack.extension.ai.provider

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

/**
 * What the tests of every provider kind send: a question, a tool, and the history after a tool call.
 */
object ProviderTestFixtures {

    const val SYSTEM_PROMPT = "You answer questions about Yontrack."

    val tool = AIToolDeclaration(
        name = "get_project",
        description = "Gets a project by name",
        inputSchema = """{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]}""".parseAsJson(),
    )

    /** First call of a conversation */
    val question = AIConversation(
        systemPrompt = SYSTEM_PROMPT,
        messages = listOf(AIUserMessage("Describe project yontrack")),
        tools = listOf(tool),
    )

    /** The conversation after the model called the tool, with its result */
    fun afterToolCall(toolCallId: String) = question.copy(
        messages = question.messages + listOf(
            AIAssistantMessage(
                text = "Let me look.",
                toolCalls = listOf(AIToolCall(toolCallId, "get_project", """{"name":"yontrack"}""".parseAsJson())),
            ),
            AIToolResultMessage(listOf(AIToolResult(toolCallId, "get_project", """{"branches":3}"""))),
        )
    )

    /** Configuration with short timeouts and no retry, for the tests */
    fun config(provider: String, model: String, code: AIConfigProperties.() -> Unit) = AIConfigProperties().apply {
        enabled = true
        this.provider = provider
        models = listOf(model)
        timeout = Duration.ofMillis(500)
        maxRetries = 0
        code()
    }

    /**
     * Checks that a call fails with the given kind of failure, and that the message does not
     * contain the secret.
     */
    inline fun <reified E : AIProviderException> assertFailure(secret: String, noinline call: () -> Unit): E {
        val ex = assertThrows<AIProviderException> { call() }
        assertIs<E>(ex, "Expected ${E::class.simpleName}, got ${ex::class.simpleName}: ${ex.message}")
        assertFalse(ex.message!!.contains(secret), "The message must not contain the secret: ${ex.message}")
        return ex
    }

    /** Delay longer than the timeout of [config] */
    val SLOW: Duration = Duration.ofSeconds(3)

    fun assertUsage(reply: AIReply, input: Long, output: Long) {
        assertEquals(input, reply.usage.inputTokens, "Input tokens")
        assertEquals(output, reply.usage.outputTokens, "Output tokens")
    }
}
