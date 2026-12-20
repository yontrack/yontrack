package net.nemerosa.ontrack.extension.ai.provider.bedrock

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
import kotlin.test.assertTrue

/**
 * The `bedrock` kind, on the Converse API, against a scripted server. The credentials come from the
 * standard AWS chain, here from its first link, the JVM system properties.
 */
class BedrockAIProviderTest {

    private lateinit var server: ScriptedHttpServer
    private lateinit var provider: AIProvider

    @BeforeEach
    fun before() {
        System.setProperty("aws.accessKeyId", ACCESS_KEY)
        System.setProperty("aws.secretAccessKey", SECRET_KEY)
        server = ScriptedHttpServer()
        val config = ProviderTestFixtures.config(provider = "bedrock", model = MODEL) {
            bedrock.region = "eu-west-1"
            bedrock.endpoint = server.baseUrl
            bedrock.maxTokens = 1000
        }
        provider = BedrockAIProviderFactory().create(config)
    }

    @AfterEach
    fun after() {
        (provider as AutoCloseable).close()
        server.close()
        System.clearProperty("aws.accessKeyId")
        System.clearProperty("aws.secretAccessKey")
    }

    @Test
    fun `A plain reply, with its usage`() {
        server.respond(END)
        val reply = provider.call(MODEL, ProviderTestFixtures.question)
        assertEquals("yontrack has 3 branches.", reply.text)
        assertTrue(reply.toolCalls.isEmpty())
        assertUsage(reply, input = 30, output = 9)

        val request = server.requests.single()
        assertEquals("/model/$MODEL/converse", request.path)
        assertTrue(request.headers["authorization"]!!.contains("Credential=$ACCESS_KEY/"), "Signed with the credentials of the chain")
        assertTrue(request.headers["authorization"]!!.contains("/eu-west-1/bedrock/"), "Signed for the region")
        val body = request.body.parseAsJson()
        assertEquals(ProviderTestFixtures.SYSTEM_PROMPT, body.path("system").path(0).path("text").asString())
        assertEquals(1000, body.path("inferenceConfig").path("maxTokens").asInt())
        assertEquals("get_project", body.path("toolConfig").path("tools").path(0).path("toolSpec").path("name").asString())
    }

    @Test
    fun `A tool call, then the tool result sent back`() {
        server.respond(TOOL_USE)
        val reply = provider.call(MODEL, ProviderTestFixtures.question)
        assertEquals("Let me look.", reply.text)
        val call = reply.toolCalls.single()
        assertEquals("t1", call.id)
        assertEquals("get_project", call.name)
        assertEquals("""{"name":"yontrack"}""".parseAsJson(), call.arguments)
        assertUsage(reply, input = 12, output = 7)

        server.respond(END)
        provider.call(MODEL, ProviderTestFixtures.afterToolCall("t1"))
        val body = server.requests.last().body
        assertTrue(body.contains("toolUse") && body.contains("toolResult") && body.contains("t1"), body)
    }

    @Test
    fun `Authentication failure`() {
        server.respond(
            """{"message":"The security token included in the request is invalid."}""",
            status = 403,
            headers = mapOf("x-amzn-ErrorType" to "UnrecognizedClientException:http://internal.amazon.com/coral/com.amazon.coral.service/"),
        )
        assertFailure<AIProviderAuthenticationException>(SECRET_KEY) { provider.call(MODEL, ProviderTestFixtures.question) }
    }

    @Test
    fun `Access denied to the model`() {
        server.respond(
            """{"message":"You don't have access to the model with the specified model ID."}""",
            status = 403,
            headers = mapOf("x-amzn-ErrorType" to "AccessDeniedException:http://internal.amazon.com/coral/com.amazon.bedrock/"),
        )
        assertFailure<AIProviderAuthenticationException>(SECRET_KEY) { provider.call(MODEL, ProviderTestFixtures.question) }
    }

    @Test
    fun `Rate limit`() {
        server.respond(
            """{"message":"Too many requests, please wait before trying again."}""",
            status = 429,
            headers = mapOf("x-amzn-ErrorType" to "ThrottlingException:http://internal.amazon.com/coral/com.amazon.bedrock/"),
        )
        assertFailure<AIProviderRateLimitException>(SECRET_KEY) { provider.call(MODEL, ProviderTestFixtures.question) }
    }

    @Test
    fun `Unknown model`() {
        server.respond(
            """{"message":"The provided model identifier is invalid."}""",
            status = 400,
            headers = mapOf("x-amzn-ErrorType" to "ValidationException:http://internal.amazon.com/coral/com.amazon.bedrock/"),
        )
        val ex = assertFailure<AIProviderUnknownModelException>(SECRET_KEY) {
            provider.call("anthropic.claude-unknown", ProviderTestFixtures.question)
        }
        assertTrue(ex.message!!.contains("anthropic.claude-unknown"), ex.message)
    }

    @Test
    fun `Timeout`() {
        server.respond(END, delay = SLOW)
        assertFailure<AIProviderTimeoutException>(SECRET_KEY) { provider.call(MODEL, ProviderTestFixtures.question) }
    }

    companion object {
        const val MODEL = "anthropic.claude-test"
        const val ACCESS_KEY = "AKIDTEST"
        const val SECRET_KEY = "aws-secret-access-key"

        val TOOL_USE = """
            {"output":{"message":{"role":"assistant","content":[{"text":"Let me look."},{"toolUse":{"toolUseId":"t1","name":"get_project","input":{"name":"yontrack"}}}]}},
             "stopReason":"tool_use","usage":{"inputTokens":12,"outputTokens":7,"totalTokens":19},"metrics":{"latencyMs":10}}
        """.trimIndent()

        val END = """
            {"output":{"message":{"role":"assistant","content":[{"text":"yontrack has 3 branches."}]}},
             "stopReason":"end_turn","usage":{"inputTokens":30,"outputTokens":9,"totalTokens":39},"metrics":{"latencyMs":10}}
        """.trimIndent()
    }
}
