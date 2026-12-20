package net.nemerosa.ontrack.extension.ai.provider.anthropic

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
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
import net.nemerosa.ontrack.extension.ai.provider.anthropic.AnthropicAIProviderTest.Companion.END
import net.nemerosa.ontrack.extension.ai.provider.anthropic.AnthropicAIProviderTest.Companion.TOOL_USE
import net.nemerosa.ontrack.extension.ai.provider.anthropic.AnthropicAIProviderTest.Companion.error
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The `anthropic` kind on Claude on Microsoft Foundry, against a scripted server standing for the
 * `/anthropic` endpoint of the Foundry resource (and for Entra ID).
 */
class AnthropicFoundryAIProviderTest {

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

    private fun provider(code: AIConfigProperties.AnthropicProperties.FoundryProperties.() -> Unit = {}): AIProvider {
        val config = ProviderTestFixtures.config(provider = "anthropic", model = DEPLOYMENT) {
            anthropic.variant = AIConfigProperties.AnthropicVariant.FOUNDRY
            anthropic.apiKey = API_KEY
            anthropic.baseUrl = "${server.baseUrl}/anthropic"
            anthropic.foundry.code()
        }
        return AnthropicAIProviderFactory().create(config).also { providers += it }
    }

    @Test
    fun `A plain reply on the Foundry endpoint, with an API key`() {
        server.respond(END)
        val reply = provider().call(DEPLOYMENT, ProviderTestFixtures.question)
        assertEquals("yontrack has 3 branches.", reply.text)
        assertUsage(reply, input = 30, output = 9)

        val request = server.requests.single()
        assertEquals("/anthropic/v1/messages", request.path)
        assertEquals(API_KEY, request.headers["x-api-key"])
        assertNull(request.headers["authorization"])
        assertEquals(DEPLOYMENT, request.body.parseAsJson().path("model").asString())
    }

    @Test
    fun `A tool call, then the tool result sent back`() {
        val provider = provider()
        server.respond(TOOL_USE)
        val reply = provider.call(DEPLOYMENT, ProviderTestFixtures.question)
        val call = reply.toolCalls.single()
        assertEquals("toolu_1", call.id)
        assertEquals("get_project", call.name)
        assertEquals("""{"name":"yontrack"}""".parseAsJson(), call.arguments)
        assertUsage(reply, input = 12, output = 7)

        server.respond(END)
        provider.call(DEPLOYMENT, ProviderTestFixtures.afterToolCall("toolu_1"))
        val body = server.requests.last().body
        assertTrue(body.contains("tool_result") && body.contains("toolu_1"), body)
    }

    @Test
    fun `Entra ID - the token of the service principal is sent as a bearer token`() {
        server.respond("""{"token_type":"Bearer","expires_in":3600,"access_token":"entra-access-token"}""")
        server.respond(END)
        server.respond(END)
        val provider = provider {
            authentication = AIConfigProperties.FoundryAuthentication.ENTRA_ID
            entraId.tenantId = "my-tenant"
            entraId.clientId = "my-client"
            entraId.clientSecret = CLIENT_SECRET
            entraId.authorityHost = server.baseUrl
        }
        provider.call(DEPLOYMENT, ProviderTestFixtures.question)
        provider.call(DEPLOYMENT, ProviderTestFixtures.question)

        val (token, first, second) = server.requests
        assertEquals("/my-tenant/oauth2/v2.0/token", token.path)
        assertTrue(token.body.contains("client_secret=$CLIENT_SECRET"), token.body)
        assertEquals("/anthropic/v1/messages", first.path)
        assertEquals("Bearer entra-access-token", first.headers["authorization"])
        assertNull(first.headers["x-api-key"])
        // The token is cached
        assertEquals("Bearer entra-access-token", second.headers["authorization"])
        assertEquals(3, server.requests.size)
    }

    @Test
    fun `Entra ID - a refused token request is an authentication failure`() {
        server.respond("""{"error":"invalid_client","error_description":"AADSTS7000215: Invalid client secret provided."}""", status = 401)
        val provider = provider {
            authentication = AIConfigProperties.FoundryAuthentication.ENTRA_ID
            entraId.tenantId = "my-tenant"
            entraId.clientId = "my-client"
            entraId.clientSecret = CLIENT_SECRET
            entraId.authorityHost = server.baseUrl
        }
        assertFailure<AIProviderAuthenticationException>(CLIENT_SECRET) {
            provider.call(DEPLOYMENT, ProviderTestFixtures.question)
        }
    }

    @Test
    fun `Authentication failure`() {
        server.respond("""{"error":{"code":"401","message":"Access denied due to invalid subscription key or wrong API endpoint."}}""", status = 401)
        assertFailure<AIProviderAuthenticationException>(API_KEY) { provider().call(DEPLOYMENT, ProviderTestFixtures.question) }
    }

    @Test
    fun `Rate limit`() {
        server.respond(error("rate_limit_error", "Too many requests"), status = 429)
        assertFailure<AIProviderRateLimitException>(API_KEY) { provider().call(DEPLOYMENT, ProviderTestFixtures.question) }
    }

    @Test
    fun `Unknown deployment`() {
        server.respond("""{"error":{"code":"DeploymentNotFound","message":"The API deployment for this resource does not exist."}}""", status = 404)
        val ex = assertFailure<AIProviderUnknownModelException>(API_KEY) {
            provider().call("no-such-deployment", ProviderTestFixtures.question)
        }
        assertTrue(ex.message!!.contains("no-such-deployment"), ex.message)
    }

    @Test
    fun `Timeout`() {
        server.respond(END, delay = SLOW)
        assertFailure<AIProviderTimeoutException>(API_KEY) { provider().call(DEPLOYMENT, ProviderTestFixtures.question) }
    }

    companion object {
        const val DEPLOYMENT = "my-claude-deployment"
        const val API_KEY = "foundry-secret-key"
        const val CLIENT_SECRET = "entra-client-secret"
    }
}
