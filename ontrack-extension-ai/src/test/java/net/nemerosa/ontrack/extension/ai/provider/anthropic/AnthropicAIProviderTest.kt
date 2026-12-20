package net.nemerosa.ontrack.extension.ai.provider.anthropic

import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderAuthenticationException
import net.nemerosa.ontrack.extension.ai.provider.AIProviderRateLimitException
import net.nemerosa.ontrack.extension.ai.provider.AIProviderTimeoutException
import net.nemerosa.ontrack.extension.ai.provider.AIProviderUnknownModelException
import net.nemerosa.ontrack.extension.ai.provider.ProviderTestFixtures
import net.nemerosa.ontrack.extension.ai.provider.ProviderTestFixtures.SLOW
import net.nemerosa.ontrack.extension.ai.provider.ProviderTestFixtures.assertFailure
import net.nemerosa.ontrack.extension.ai.provider.ProviderTestFixtures.assertUsage
import net.nemerosa.ontrack.extension.ai.provider.ScriptedHttpServer
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The `anthropic` kind on the Anthropic API, against a scripted server.
 */
class AnthropicAIProviderTest {

    private lateinit var server: ScriptedHttpServer
    private lateinit var provider: AIProvider

    @BeforeEach
    fun before() {
        server = ScriptedHttpServer()
        val config = ProviderTestFixtures.config(provider = "anthropic", model = MODEL) {
            anthropic.apiKey = API_KEY
            anthropic.baseUrl = server.baseUrl
            anthropic.maxTokens = 1000
        }
        provider = AnthropicAIProviderFactory().create(config)
    }

    @AfterEach
    fun after() {
        (provider as AutoCloseable).close()
        server.close()
    }

    @Test
    fun `A plain reply, with its usage`() {
        server.respond(END)
        val reply = provider.call(MODEL, ProviderTestFixtures.question)
        assertEquals("yontrack has 3 branches.", reply.text)
        assertTrue(reply.toolCalls.isEmpty())
        assertUsage(reply, input = 30, output = 9)

        val request = server.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/v1/messages", request.path)
        // Anthropic SDK 3.x sends the API key as a bearer token
        assertEquals("Bearer $API_KEY", request.headers["authorization"])
        val body = request.body.parseAsJson()
        assertEquals(MODEL, body.path("model").asString())
        assertEquals(1000, body.path("max_tokens").asInt())
        assertTrue(body.path("system").toString().contains(ProviderTestFixtures.SYSTEM_PROMPT), "System prompt")
        assertEquals("get_project", body.path("tools").path(0).path("name").asString())
    }

    @Test
    fun `A tool call, then the tool result sent back`() {
        server.respond(TOOL_USE)
        val reply = provider.call(MODEL, ProviderTestFixtures.question)
        assertEquals("Let me look.", reply.text)
        val call = reply.toolCalls.single()
        assertEquals("toolu_1", call.id)
        assertEquals("get_project", call.name)
        assertEquals("""{"name":"yontrack"}""".parseAsJson(), call.arguments)
        assertUsage(reply, input = 12, output = 7)

        server.respond(END)
        val second = provider.call(MODEL, ProviderTestFixtures.afterToolCall("toolu_1"))
        assertEquals("yontrack has 3 branches.", second.text)
        val body = server.requests.last().body
        assertTrue(body.contains("tool_use"), body)
        assertTrue(body.contains("tool_result"), body)
        assertTrue(body.contains("toolu_1"), body)
    }

    @Test
    fun `Authentication failure`() {
        server.respond(error("authentication_error", "invalid x-api-key"), status = 401)
        assertFailure<AIProviderAuthenticationException>(API_KEY) { provider.call(MODEL, ProviderTestFixtures.question) }
    }

    @Test
    fun `Rate limit`() {
        server.respond(error("rate_limit_error", "Too many requests"), status = 429)
        assertFailure<AIProviderRateLimitException>(API_KEY) { provider.call(MODEL, ProviderTestFixtures.question) }
    }

    @Test
    fun `Unknown model`() {
        server.respond(error("not_found_error", "model: claude-unknown"), status = 404)
        val ex = assertFailure<AIProviderUnknownModelException>(API_KEY) {
            provider.call("claude-unknown", ProviderTestFixtures.question)
        }
        assertTrue(ex.message!!.contains("claude-unknown"), ex.message)
    }

    @Test
    fun `Timeout`() {
        server.respond(END, delay = SLOW)
        assertFailure<AIProviderTimeoutException>(API_KEY) { provider.call(MODEL, ProviderTestFixtures.question) }
    }

    @Test
    fun `A reply with no text`() {
        server.respond(
            """{"id":"msg_3","type":"message","role":"assistant","model":"$MODEL","content":[],
               "stop_reason":"end_turn","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":0}}"""
        )
        val reply = provider.call(MODEL, ProviderTestFixtures.question)
        assertNull(reply.text)
    }

    companion object {
        const val MODEL = "claude-test"
        const val API_KEY = "sk-ant-secret-key"

        val TOOL_USE = """
            {"id":"msg_1","type":"message","role":"assistant","model":"$MODEL",
             "content":[{"type":"text","text":"Let me look."},{"type":"tool_use","id":"toolu_1","name":"get_project","input":{"name":"yontrack"}}],
             "stop_reason":"tool_use","stop_sequence":null,"usage":{"input_tokens":12,"output_tokens":7}}
        """.trimIndent()

        val END = """
            {"id":"msg_2","type":"message","role":"assistant","model":"$MODEL",
             "content":[{"type":"text","text":"yontrack has 3 branches."}],
             "stop_reason":"end_turn","stop_sequence":null,"usage":{"input_tokens":30,"output_tokens":9}}
        """.trimIndent()

        fun error(type: String, message: String) =
            """{"type":"error","error":{"type":"$type","message":"$message"}}"""
    }
}
