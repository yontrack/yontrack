package net.nemerosa.ontrack.extension.ai.provider.anthropic

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIProviderAuthenticationException
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClientResponseException
import org.springframework.web.client.RestTemplate
import tools.jackson.databind.JsonNode
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.function.Supplier

/**
 * Bearer tokens for Claude on Microsoft Foundry, from Microsoft Entra ID, with no Azure SDK: the
 * client credentials flow of the Microsoft identity platform, authenticated with a client secret
 * (service principal) or with the federated token of a workload identity (AKS), for the scope of
 * the Azure AI services.
 *
 * Managed identities (the instance metadata endpoint) are not supported.
 *
 * Called by the Foundry backend of the Anthropic SDK for every request. The token is kept in memory
 * until shortly before it expires: it is a credential of this replica, not shared state (ADR 0021),
 * and each replica gets its own.
 *
 * @property properties Entra ID options
 * @property restTemplate Client of the token endpoint
 * @property clock Clock, for the expiry
 */
class EntraIdTokenSupplier(
    private val properties: AIConfigProperties.EntraIdProperties,
    private val restTemplate: RestTemplate,
    private val clock: Clock = Clock.systemUTC(),
) : Supplier<String> {

    private class Token(val value: String, val expiresAt: Instant)

    @Volatile
    private var token: Token? = null

    private val tokenUrl: String =
        "${properties.authorityHost.trim().trimEnd('/')}/${properties.tenantId.trim()}/oauth2/v2.0/token"

    override fun get(): String {
        val current = token
        if (current != null && clock.instant().isBefore(current.expiresAt)) {
            return current.value
        }
        return synchronized(this) {
            val again = token
            if (again != null && clock.instant().isBefore(again.expiresAt)) {
                again.value
            } else {
                requestToken().also { token = it }.value
            }
        }
    }

    private fun requestToken(): Token {
        val form = LinkedMultiValueMap<String, String>().apply {
            add("grant_type", "client_credentials")
            add("client_id", properties.clientId.trim())
            add("scope", SCOPE)
            if (properties.clientSecret.isNotBlank()) {
                add("client_secret", properties.clientSecret)
            } else {
                add("client_assertion_type", CLIENT_ASSERTION_TYPE)
                add("client_assertion", Files.readString(Path.of(properties.federatedTokenFile.trim())).trim())
            }
        }
        val headers = HttpHeaders().apply { contentType = MediaType.APPLICATION_FORM_URLENCODED }
        val response = try {
            restTemplate.postForObject(tokenUrl, HttpEntity(form, headers), JsonNode::class.java)
        } catch (ex: RestClientResponseException) {
            throw failure(ex.statusCode.value(), ex)
        } catch (ex: Exception) {
            throw failure(null, ex)
        }
        val accessToken = response?.path("access_token")?.asString()
            ?.takeIf { it.isNotBlank() }
            ?: throw failure(null, null)
        val expiresIn = response.path("expires_in").asLong(DEFAULT_EXPIRES_IN)
        return Token(
            value = accessToken,
            expiresAt = clock.instant().plusSeconds(expiresIn).minus(REFRESH_MARGIN),
        )
    }

    private fun failure(status: Int?, cause: Exception?) = AIProviderAuthenticationException(
        "The ${AnthropicAIProviderFactory.KIND} provider could not get an Entra ID token for the client " +
                "${properties.clientId.trim()} of the tenant ${properties.tenantId.trim()}" +
                (status?.let { " (HTTP $it)" } ?: "") + ".",
        cause,
    )

    companion object {
        /** Scope of the Azure AI services, Foundry included */
        const val SCOPE = "https://cognitiveservices.azure.com/.default"

        private const val CLIENT_ASSERTION_TYPE = "urn:ietf:params:oauth:client-assertion-type:jwt-bearer"
        private const val DEFAULT_EXPIRES_IN = 3600L
        private val REFRESH_MARGIN: Duration = Duration.ofMinutes(5)
    }
}
