package net.nemerosa.ontrack.extension.ai.provider.openai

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
 * The `openai-compatible` kind, against a scripted server speaking the Chat Completions API, with
 * the error shapes of OpenAI, Ollama, vLLM and LiteLLM.
 */
class OpenAICompatibleAIProviderTest {

    private lateinit var server: ScriptedHttpServer
    private val providers = mutableListOf<AIProvider>()

    @BeforeEach
    fun before() {
        server = ScriptedHttpServer()
    }

    @AfterEach
    fun after() {
        providers.forEach { (it as AutoCloseable).close() }
        server.close()
    }

    private fun provider(apiKey: String = API_KEY): AIProvider {
        val config = ProviderTestFixtures.config(provider = "openai-compatible", model = MODEL) {
            openaiCompatible.baseUrl = "${server.baseUrl}/v1"
            openaiCompatible.apiKey = apiKey
        }
        return OpenAICompatibleAIProviderFactory().create(config).also { providers += it }
    }

    @Test
    fun `A plain reply, with its usage`() {
        server.respond(END)
        val reply = provider().call(MODEL, ProviderTestFixtures.question)
        assertEquals("yontrack has 3 branches.", reply.text)
        assertTrue(reply.toolCalls.isEmpty())
        assertUsage(reply, input = 30, output = 9)

        val request = server.requests.single()
        assertEquals("/v1/chat/completions", request.path)
        assertEquals("Bearer $API_KEY", request.headers["authorization"])
        val body = request.body.parseAsJson()
        assertEquals(MODEL, body.path("model").asString())
        assertEquals("system", body.path("messages").path(0).path("role").asString())
        assertEquals("get_project", body.path("tools").path(0).path("function").path("name").asString())
    }

    @Test
    fun `No key - no authorization header (Ollama, vLLM)`() {
        server.respond(END)
        provider(apiKey = "").call(MODEL, ProviderTestFixtures.question)
        assertNull(server.requests.single().headers["authorization"])
    }

    @Test
    fun `A tool call, then the tool result sent back`() {
        val provider = provider()
        server.respond(TOOL_CALL)
        val reply = provider.call(MODEL, ProviderTestFixtures.question)
        assertNull(reply.text)
        val call = reply.toolCalls.single()
        assertEquals("call_1", call.id)
        assertEquals("get_project", call.name)
        assertEquals("""{"name":"yontrack"}""".parseAsJson(), call.arguments)
        assertUsage(reply, input = 12, output = 7)

        server.respond(END)
        provider.call(MODEL, ProviderTestFixtures.afterToolCall("call_1"))
        val messages = server.requests.last().body.parseAsJson().path("messages")
        val assistant = messages.values().first { it.path("role").asString() == "assistant" }
        assertEquals("call_1", assistant.path("tool_calls").path(0).path("id").asString())
        val tool = messages.values().first { it.path("role").asString() == "tool" }
        assertEquals("call_1", tool.path("tool_call_id").asString())
    }

    @Test
    fun `Authentication failure`() {
        server.respond(
            """{"error":{"message":"Incorrect API key provided: sk-***","type":"invalid_request_error","param":null,"code":"invalid_api_key"}}""",
            status = 401
        )
        assertFailure<AIProviderAuthenticationException>(API_KEY) { provider().call(MODEL, ProviderTestFixtures.question) }
    }

    @Test
    fun `Rate limit`() {
        server.respond(
            """{"error":{"message":"Rate limit reached","type":"requests","param":null,"code":"rate_limit_exceeded"}}""",
            status = 429
        )
        assertFailure<AIProviderRateLimitException>(API_KEY) { provider().call(MODEL, ProviderTestFixtures.question) }
    }

    @Test
    fun `Unknown model - OpenAI and Ollama answer 404`() {
        server.respond(
            """{"error":{"message":"The model `gpt-unknown` does not exist","type":"invalid_request_error","param":null,"code":"model_not_found"}}""",
            status = 404
        )
        val ex = assertFailure<AIProviderUnknownModelException>(API_KEY) {
            provider().call("gpt-unknown", ProviderTestFixtures.question)
        }
        assertTrue(ex.message!!.contains("gpt-unknown"), ex.message)
    }

    @Test
    fun `Unknown model - LiteLLM answers 400`() {
        server.respond(
            """{"error":{"message":"Invalid model name passed in model=gpt-unknown","type":"invalid_request_error","param":"model","code":"400"}}""",
            status = 400
        )
        assertFailure<AIProviderUnknownModelException>(API_KEY) {
            provider().call("gpt-unknown", ProviderTestFixtures.question)
        }
    }

    @Test
    fun `Timeout`() {
        server.respond(END, delay = SLOW)
        assertFailure<AIProviderTimeoutException>(API_KEY) { provider().call(MODEL, ProviderTestFixtures.question) }
    }

    companion object {
        const val MODEL = "gpt-test"
        const val API_KEY = "sk-openai-secret-key"

        val TOOL_CALL = """
            {"id":"c1","object":"chat.completion","created":1,"model":"$MODEL",
             "choices":[{"index":0,"finish_reason":"tool_calls","logprobs":null,
               "message":{"role":"assistant","content":null,"refusal":null,
                 "tool_calls":[{"id":"call_1","type":"function","function":{"name":"get_project","arguments":"{\"name\":\"yontrack\"}"}}]}}],
             "usage":{"prompt_tokens":12,"completion_tokens":7,"total_tokens":19}}
        """.trimIndent()

        val END = """
            {"id":"c2","object":"chat.completion","created":2,"model":"$MODEL",
             "choices":[{"index":0,"finish_reason":"stop","logprobs":null,
               "message":{"role":"assistant","content":"yontrack has 3 branches.","refusal":null}}],
             "usage":{"prompt_tokens":30,"completion_tokens":9,"total_tokens":39}}
        """.trimIndent()
    }
}
