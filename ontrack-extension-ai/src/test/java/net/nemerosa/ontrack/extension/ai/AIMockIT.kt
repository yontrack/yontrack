package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.license.AILicensedFeatureProvider.Companion.FEATURE_AI
import net.nemerosa.ontrack.extension.ai.provider.AIAssistantMessage
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIToolDeclaration
import net.nemerosa.ontrack.extension.ai.provider.AIToolResult
import net.nemerosa.ontrack.extension.ai.provider.AIToolResultMessage
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import net.nemerosa.ontrack.extension.license.DevLicenseService
import net.nemerosa.ontrack.extension.license.control.LicenseFeatureException
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The assistant enabled on the `mock` provider: a scripted exchange through the service, the
 * availability given to the UI, and the licence checked on every call.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-small,mock-large",
        "ontrack.config.extension.ai.default-model=mock-small",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=" +
                """[{"toolCalls": [{"id": "call-1", "name": "graphql", "arguments": {"query": "{ projects { name } }"}}], "usage": {"inputTokens": 12, "outputTokens": 7}}, """ +
                """{"text": "There is one project.", "usage": {"inputTokens": 30, "outputTokens": 9}}]""",
    ]
)
class AIMockIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var aiService: AIService

    @Autowired
    private lateinit var devLicenseService: DevLicenseService

    private fun <T> withoutAILicence(code: () -> T): T {
        devLicenseService.setFeatureEnabled(FEATURE_AI, false)
        return try {
            code()
        } finally {
            devLicenseService.setFeatureEnabled(FEATURE_AI, true)
        }
    }

    private val conversation = AIConversation(
        systemPrompt = "You answer questions about Yontrack.",
        messages = listOf(AIUserMessage("How many projects?")),
        tools = listOf(
            AIToolDeclaration(
                name = "graphql",
                description = "Runs a GraphQL query",
                inputSchema = """{"type": "object", "properties": {"query": {"type": "string"}}}""".parseAsJson(),
            )
        ),
    )

    @Test
    fun `A scripted exchange - a tool call, then the final answer`() {
        asAdmin {
            val first = aiService.call(conversation)
            assertNull(first.text)
            val call = first.toolCalls.single()
            assertEquals("call-1", call.id)
            assertEquals("graphql", call.name)
            assertEquals(mapOf("query" to "{ projects { name } }").asJson(), call.arguments)
            assertEquals(19, first.usage.totalTokens)

            val second = aiService.call(
                conversation.copy(
                    messages = conversation.messages + listOf(
                        AIAssistantMessage(text = first.text, toolCalls = first.toolCalls),
                        AIToolResultMessage(listOf(AIToolResult(call.id, call.name, """{"projects": [{"name": "P"}]}"""))),
                    )
                ),
                model = "mock-large",
            )
            assertEquals("There is one project.", second.text)
            assertTrue(second.toolCalls.isEmpty())
            assertEquals(30, second.usage.inputTokens)
            assertEquals(9, second.usage.outputTokens)
        }
    }

    @Test
    fun `A model which is not allowed is refused`() {
        val ex = assertThrows<AIModelNotAllowedException> {
            asAdmin { aiService.call(conversation, model = "gpt-unknown") }
        }
        assertEquals(
            "The model `gpt-unknown` is not one of the models allowed for the AI assistant (ontrack.config.extension.ai.models).",
            ex.message
        )
    }

    @Test
    fun `Licence off - calling the model is refused`() {
        withoutAILicence {
            val ex = assertThrows<LicenseFeatureException> {
                asAdmin { aiService.call(conversation) }
            }
            assertEquals("Feature not allowed by the license: extension.ai", ex.message)
        }
    }

    @Test
    fun `The licence is checked on every call, never cached`() {
        asAdmin {
            assertEquals("There is one project.", aiService.call(conversation.copy(messages = conversation.messages + AIAssistantMessage(text = null))).text)
            withoutAILicence {
                assertThrows<LicenseFeatureException> { aiService.call(conversation) }
            }
            assertEquals(19, aiService.call(conversation).usage.totalTokens)
        }
    }

    @Test
    fun `GraphQL - the assistant is available, with its models`() {
        asAdmin {
            run("{ aiAssistant { available models defaultModel maxMessageLength maxTurnsPerSession } }") { data ->
                val node = data.path("aiAssistant")
                assertEquals(true, node.path("available").asBoolean())
                assertEquals(50, node.path("maxTurnsPerSession").asInt(), "The default cap on the turns")
                assertEquals(listOf("mock-small", "mock-large"), node.path("models").values().map { it.asString() })
                assertEquals("mock-small", node.path("defaultModel").asString())
                assertEquals(4000, node.path("maxMessageLength").asInt())
            }
        }
    }

    @Test
    fun `GraphQL - licence off, the assistant is unavailable`() {
        withoutAILicence {
            asAdmin {
                run("{ aiAssistant { available models defaultModel } }") { data ->
                    val node = data.path("aiAssistant")
                    assertEquals(false, node.path("available").asBoolean())
                    assertEquals(0, node.path("models").size())
                    assertTrue(node.path("defaultModel").isNull)
                }
            }
        }
    }

    @Test
    fun `GraphQL - the type exposes no endpoint nor credential`() {
        asUser {
            run(
                """{
                    __type(name: "AIAssistantAvailability") {
                        fields { name type { kind name ofType { kind name ofType { kind name ofType { name } } } } }
                    }
                }"""
            ) { data ->
                val types = data.path("__type").path("fields").values().associate { field ->
                    field.path("name").asString() to typeOf(field.path("type"))
                }
                assertEquals(
                    mapOf(
                        "available" to "Boolean!",
                        "defaultModel" to "String",
                        "maxMessageLength" to "Int",
                        "maxTurnsPerSession" to "Int",
                        "models" to "[String!]!",
                    ),
                    types
                )
            }
        }
    }

    /** SDL notation of an introspected type. */
    private fun typeOf(type: JsonNode): String = when (type.path("kind").asString()) {
        "NON_NULL" -> typeOf(type.path("ofType")) + "!"
        "LIST" -> "[" + typeOf(type.path("ofType")) + "]"
        else -> type.path("name").asString()
    }
}
