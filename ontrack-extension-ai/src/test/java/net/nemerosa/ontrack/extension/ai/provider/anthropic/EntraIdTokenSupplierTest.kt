package net.nemerosa.ontrack.extension.ai.provider.anthropic

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIProviderAuthenticationException
import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.ExpectedCount
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class EntraIdTokenSupplierTest {

    private lateinit var restClient: RestClient
    private lateinit var server: MockRestServiceServer
    private var now = Instant.parse("2026-12-20T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant(): Instant = now
    }

    @BeforeEach
    fun before() {
        val builder = restClientBuilder()
        server = MockRestServiceServer.bindTo(builder).build()
        restClient = builder.build()
    }

    private fun properties(code: AIConfigProperties.EntraIdProperties.() -> Unit = {}) =
        AIConfigProperties.EntraIdProperties().apply {
            tenantId = "my-tenant"
            clientId = "my-client"
            code()
        }

    private fun form(vararg entries: Pair<String, String>) = LinkedMultiValueMap<String, String>().apply {
        entries.forEach { (name, value) -> add(name, value) }
    }

    private fun tokenResponse(token: String, expiresIn: Long = 3600) = withSuccess(
        """{"token_type":"Bearer","expires_in":$expiresIn,"access_token":"$token"}""",
        MediaType.APPLICATION_JSON,
    )

    @Test
    fun `Client credentials with a secret`() {
        server.expect(requestTo("https://login.microsoftonline.com/my-tenant/oauth2/v2.0/token"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(
                content().formData(
                    form(
                        "grant_type" to "client_credentials",
                        "client_id" to "my-client",
                        "scope" to "https://cognitiveservices.azure.com/.default",
                        "client_secret" to "the-secret",
                    )
                )
            )
            .andRespond(tokenResponse("token-1"))
        val supplier = EntraIdTokenSupplier(properties { clientSecret = "the-secret" }, restClient, clock)
        assertEquals("token-1", supplier.get())
        server.verify()
    }

    @Test
    fun `Workload identity - the federated token is read from its file at each request`(@TempDir dir: Path) {
        val file = dir.resolve("token")
        Files.writeString(file, "federated-1\n")
        server.expect(requestTo("https://login.microsoftonline.com/my-tenant/oauth2/v2.0/token"))
            .andExpect(
                content().formData(
                    form(
                        "grant_type" to "client_credentials",
                        "client_id" to "my-client",
                        "scope" to "https://cognitiveservices.azure.com/.default",
                        "client_assertion_type" to "urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
                        "client_assertion" to "federated-1",
                    )
                )
            )
            .andRespond(tokenResponse("token-1", expiresIn = 600))
        server.expect(requestTo("https://login.microsoftonline.com/my-tenant/oauth2/v2.0/token"))
            .andExpect(content().formData(
                form(
                    "grant_type" to "client_credentials",
                    "client_id" to "my-client",
                    "scope" to "https://cognitiveservices.azure.com/.default",
                    "client_assertion_type" to "urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
                    "client_assertion" to "federated-2",
                )
            ))
            .andRespond(tokenResponse("token-2"))
        val supplier = EntraIdTokenSupplier(properties { federatedTokenFile = file.toString() }, restClient, clock)
        assertEquals("token-1", supplier.get())
        Files.writeString(file, "federated-2")
        now = now.plus(Duration.ofMinutes(10))
        assertEquals("token-2", supplier.get())
        server.verify()
    }

    @Test
    fun `The token is cached until shortly before it expires`() {
        server.expect(ExpectedCount.once(), requestTo("https://login.microsoftonline.com/my-tenant/oauth2/v2.0/token"))
            .andRespond(tokenResponse("token-1", expiresIn = 3600))
        server.expect(ExpectedCount.once(), requestTo("https://login.microsoftonline.com/my-tenant/oauth2/v2.0/token"))
            .andRespond(tokenResponse("token-2", expiresIn = 3600))
        val supplier = EntraIdTokenSupplier(properties { clientSecret = "the-secret" }, restClient, clock)
        assertEquals("token-1", supplier.get())
        now = now.plus(Duration.ofMinutes(50))
        assertEquals("token-1", supplier.get())
        now = now.plus(Duration.ofMinutes(6))
        assertEquals("token-2", supplier.get())
        server.verify()
    }

    @Test
    fun `Another authority host`() {
        server.expect(requestTo("https://login.microsoftonline.us/my-tenant/oauth2/v2.0/token"))
            .andRespond(tokenResponse("token-1"))
        val supplier = EntraIdTokenSupplier(
            properties {
                clientSecret = "the-secret"
                authorityHost = "https://login.microsoftonline.us/"
            },
            restClient,
            clock,
        )
        assertEquals("token-1", supplier.get())
        server.verify()
    }

    @Test
    fun `A refused request is an authentication failure, with no secret`() {
        server.expect(requestTo("https://login.microsoftonline.com/my-tenant/oauth2/v2.0/token"))
            .andRespond(
                withStatus(HttpStatus.UNAUTHORIZED)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("""{"error":"invalid_client","error_description":"AADSTS7000215: Invalid client secret provided."}""")
            )
        val supplier = EntraIdTokenSupplier(properties { clientSecret = "the-secret" }, restClient, clock)
        val ex = assertThrows<AIProviderAuthenticationException> { supplier.get() }
        assertEquals(
            "The anthropic provider could not get an Entra ID token for the client my-client of the tenant my-tenant (HTTP 401).",
            ex.message
        )
        assertFalse(ex.message!!.contains("the-secret"))
    }
}
