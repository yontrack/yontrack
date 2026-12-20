package net.nemerosa.ontrack.extension.ai.provider

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.AnthropicVariant
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.FoundryAuthentication
import net.nemerosa.ontrack.extension.ai.provider.anthropic.AnthropicAIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.bedrock.BedrockAIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.openai.OpenAICompatibleAIProviderFactory
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * A missing endpoint or credential is refused at startup rather than passed on as a null, which the
 * SDKs would replace with an environment variable.
 */
class ProviderValidationTest {

    private fun config(code: AIConfigProperties.() -> Unit) = AIConfigProperties().apply {
        enabled = true
        models = listOf("some-model")
        code()
    }

    private val anthropic = AnthropicAIProviderFactory()
    private val bedrock = BedrockAIProviderFactory()
    private val openai = OpenAICompatibleAIProviderFactory()

    // anthropic - Anthropic API

    @Test
    fun `anthropic - complete with a key only, on the default endpoint`() {
        assertEquals(emptyList(), anthropic.validate(config { this.anthropic.apiKey = "secret" }))
    }

    @Test
    fun `anthropic - the key is required`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.anthropic.api-key must be set for the anthropic provider"),
            anthropic.validate(config { })
        )
    }

    @Test
    fun `anthropic - the base URL must be an HTTP URL`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.anthropic.base-url must be an http or https URL"),
            anthropic.validate(config {
                this.anthropic.apiKey = "secret"
                this.anthropic.baseUrl = "not a url"
            })
        )
    }

    @Test
    fun `anthropic - max tokens must be positive`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.anthropic.max-tokens must be greater than 0"),
            anthropic.validate(config {
                this.anthropic.apiKey = "secret"
                this.anthropic.maxTokens = 0
            })
        )
    }

    @Test
    fun `Common - timeout and retries`() {
        assertEquals(
            listOf(
                "ontrack.config.extension.ai.timeout must be greater than 0",
                "ontrack.config.extension.ai.max-retries must not be negative",
            ),
            anthropic.validate(config {
                this.anthropic.apiKey = "secret"
                timeout = Duration.ZERO
                maxRetries = -1
            })
        )
    }

    // anthropic - Foundry

    private fun foundry(code: AIConfigProperties.AnthropicProperties.() -> Unit) = config {
        this.anthropic.variant = AnthropicVariant.FOUNDRY
        this.anthropic.code()
    }

    @Test
    fun `foundry - complete with a resource and a key`() {
        assertEquals(emptyList(), anthropic.validate(foundry {
            foundry.resource = "my-resource"
            apiKey = "secret"
        }))
    }

    @Test
    fun `foundry - the resource or the base URL is required`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.anthropic.foundry.resource or ontrack.config.extension.ai.anthropic.base-url must be set for Claude on Foundry"),
            anthropic.validate(foundry { apiKey = "secret" })
        )
    }

    @Test
    fun `foundry - not both the resource and the base URL`() {
        assertEquals(
            listOf("Only one of ontrack.config.extension.ai.anthropic.foundry.resource and ontrack.config.extension.ai.anthropic.base-url can be set"),
            anthropic.validate(foundry {
                apiKey = "secret"
                foundry.resource = "my-resource"
                baseUrl = "https://my-resource.services.ai.azure.com/anthropic"
            })
        )
    }

    @Test
    fun `foundry - the key is required with the API key authentication`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.anthropic.api-key must be set for the anthropic provider"),
            anthropic.validate(foundry { foundry.resource = "my-resource" })
        )
    }

    @Test
    fun `foundry - Entra ID needs a tenant, a client and one of a secret or a federated token file`() {
        assertEquals(
            listOf(
                "ontrack.config.extension.ai.anthropic.foundry.entra-id.tenant-id must be set for the Entra ID authentication",
                "ontrack.config.extension.ai.anthropic.foundry.entra-id.client-id must be set for the Entra ID authentication",
                "ontrack.config.extension.ai.anthropic.foundry.entra-id.client-secret or ontrack.config.extension.ai.anthropic.foundry.entra-id.federated-token-file must be set for the Entra ID authentication",
            ),
            anthropic.validate(foundry {
                foundry.resource = "my-resource"
                foundry.authentication = FoundryAuthentication.ENTRA_ID
            })
        )
    }

    @Test
    fun `foundry - Entra ID, not both a secret and a federated token file`() {
        val problems = anthropic.validate(foundry {
            foundry.resource = "my-resource"
            foundry.authentication = FoundryAuthentication.ENTRA_ID
            foundry.entraId.tenantId = "tenant"
            foundry.entraId.clientId = "client"
            foundry.entraId.clientSecret = "entra-secret"
            foundry.entraId.federatedTokenFile = "/var/run/secrets/azure/tokens/azure-identity-token"
        })
        assertEquals(
            listOf("Only one of ontrack.config.extension.ai.anthropic.foundry.entra-id.client-secret and ontrack.config.extension.ai.anthropic.foundry.entra-id.federated-token-file can be set"),
            problems
        )
        assertFalse(problems.any { it.contains("entra-secret") })
    }

    @Test
    fun `foundry - Entra ID, complete with no API key`() {
        assertEquals(emptyList(), anthropic.validate(foundry {
            foundry.resource = "my-resource"
            foundry.authentication = FoundryAuthentication.ENTRA_ID
            foundry.entraId.tenantId = "tenant"
            foundry.entraId.clientId = "client"
            foundry.entraId.clientSecret = "entra-secret"
        }))
    }

    // bedrock

    @Test
    fun `bedrock - complete with a region`() {
        assertEquals(emptyList(), bedrock.validate(config { this.bedrock.region = "eu-west-1" }))
    }

    @Test
    fun `bedrock - the region is required`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.bedrock.region must be set for the bedrock provider"),
            bedrock.validate(config { })
        )
    }

    @Test
    fun `bedrock - the endpoint must be an HTTP URL`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.bedrock.endpoint must be an http or https URL"),
            bedrock.validate(config {
                this.bedrock.region = "eu-west-1"
                this.bedrock.endpoint = "bedrock"
            })
        )
    }

    // openai-compatible

    @Test
    fun `openai-compatible - complete with a base URL, the key is optional`() {
        assertEquals(emptyList(), openai.validate(config { openaiCompatible.baseUrl = "http://localhost:11434/v1" }))
    }

    @Test
    fun `openai-compatible - the base URL is required`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.openai-compatible.base-url must be set for the openai-compatible provider"),
            openai.validate(config { openaiCompatible.apiKey = "secret" })
        )
    }
}
