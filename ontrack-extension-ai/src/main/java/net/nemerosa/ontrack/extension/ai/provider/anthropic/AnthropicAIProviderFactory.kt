package net.nemerosa.ontrack.extension.ai.provider.anthropic

import com.anthropic.backends.AnthropicBackend
import com.anthropic.backends.Backend
import com.anthropic.client.AnthropicClientAsyncImpl
import com.anthropic.client.AnthropicClientImpl
import com.anthropic.core.ClientOptions
import com.anthropic.core.Timeout
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.foundry.backends.FoundryBackend
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.AnthropicVariant
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.FoundryAuthentication
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.AIProviderValidation
import net.nemerosa.ontrack.extension.ai.provider.ConditionalOnAIEnabled
import net.nemerosa.ontrack.extension.ai.provider.springai.AIProviderError
import net.nemerosa.ontrack.extension.ai.provider.springai.AIProviderErrors
import net.nemerosa.ontrack.extension.ai.provider.springai.SpringAIProvider
import net.nemerosa.ontrack.extension.support.client.restClientBuilder
import org.springframework.ai.anthropic.AnthropicChatModel
import org.springframework.ai.anthropic.AnthropicChatOptions
import org.springframework.ai.anthropic.http.okhttp.SpringAiAnthropicHttpClient
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.stereotype.Component

/**
 * The `anthropic` provider kind: Claude, on the Anthropic API or on Microsoft Foundry
 * (`anthropic.variant`), through Spring AI's Anthropic module.
 *
 * The client of the Anthropic SDK is built here, never by `AnthropicSetup`, with the backend of the
 * variant: [AnthropicBackend] or the SDK's [FoundryBackend]. Both are given the endpoint and the
 * credentials explicitly, so that nothing is read from the environment (`ANTHROPIC_API_KEY`,
 * `ANTHROPIC_BASE_URL`...). The HTTP client is Spring AI's OkHttp one: it takes the timeout, and
 * uses the proxy settings of the JVM (`https.proxyHost`...), as no proxy is given to it.
 */
@Component
@ConditionalOnAIEnabled
class AnthropicAIProviderFactory : AIProviderFactory {

    override val kind: String = KIND

    override fun validate(config: AIConfigProperties): List<String> {
        val anthropic = config.anthropic
        val problems = AIProviderValidation.common(config).toMutableList()
        val foundry = anthropic.variant == AnthropicVariant.FOUNDRY
        if (foundry) {
            problems += validateFoundry(anthropic)
        }
        if (!foundry || anthropic.foundry.authentication == FoundryAuthentication.API_KEY) {
            problems += listOfNotNull(AIProviderValidation.required(KIND, API_KEY, anthropic.apiKey))
        }
        problems += listOfNotNull(
            AIProviderValidation.url(BASE_URL, anthropic.baseUrl),
            AIProviderValidation.positive(MAX_TOKENS, anthropic.maxTokens),
        )
        return problems
    }

    private fun validateFoundry(anthropic: AIConfigProperties.AnthropicProperties): List<String> {
        val problems = mutableListOf<String>()
        val resource = anthropic.foundry.resource
        if (resource.isBlank() && anthropic.baseUrl.isBlank()) {
            problems += "$FOUNDRY_RESOURCE or $BASE_URL must be set for Claude on Foundry"
        } else if (resource.isNotBlank() && anthropic.baseUrl.isNotBlank()) {
            problems += "Only one of $FOUNDRY_RESOURCE and $BASE_URL can be set"
        }
        if (anthropic.foundry.authentication == FoundryAuthentication.ENTRA_ID) {
            val entraId = anthropic.foundry.entraId
            if (entraId.tenantId.isBlank()) {
                problems += "$ENTRA_ID.tenant-id must be set for the Entra ID authentication"
            }
            if (entraId.clientId.isBlank()) {
                problems += "$ENTRA_ID.client-id must be set for the Entra ID authentication"
            }
            if (entraId.clientSecret.isBlank() && entraId.federatedTokenFile.isBlank()) {
                problems += "$ENTRA_ID.client-secret or $ENTRA_ID.federated-token-file must be set for the Entra ID authentication"
            } else if (entraId.clientSecret.isNotBlank() && entraId.federatedTokenFile.isNotBlank()) {
                problems += "Only one of $ENTRA_ID.client-secret and $ENTRA_ID.federated-token-file can be set"
            }
            problems += listOfNotNull(AIProviderValidation.url("$ENTRA_ID.authority-host", entraId.authorityHost))
        }
        return problems
    }

    override fun create(config: AIConfigProperties): AIProvider {
        val anthropic = config.anthropic
        val backend = backend(config)
        val timeout = Timeout.builder().request(config.timeout).read(config.timeout).build()
        val httpClient = SpringAiAnthropicHttpClient.builder()
            .backend(backend)
            .timeout(timeout)
            .build()
        val clientOptions = ClientOptions.builder()
            .httpClient(httpClient)
            .backend(backend)
            .baseUrl(backend.baseUrl())
            .timeout(timeout)
            .maxRetries(config.maxRetries)
            .build()
        // Both clients built here: given none, the model builder would build them from the environment
        val client = AnthropicClientImpl(clientOptions)
        val asyncClient = AnthropicClientAsyncImpl(clientOptions)
        val chatModel = AnthropicChatModel.builder()
            .anthropicClient(client)
            .anthropicClientAsync(asyncClient)
            .options(AnthropicChatOptions.builder().maxTokens(anthropic.maxTokens).build())
            .build()
        return SpringAIProvider(
            kind = KIND,
            chatModel = chatModel,
            optionsFactory = { model, tools, outputSchema ->
                AnthropicChatOptions.builder()
                    .model(model)
                    .maxTokens(anthropic.maxTokens)
                    .toolCallbacks(tools)
                    .apply { outputSchema?.let { outputSchema(it) } }
                    .build()
            },
            errors = AIProviderErrors(KIND) { error ->
                (error as? AnthropicServiceException)?.let { AIProviderError(it.statusCode()) }
            },
            resources = listOf(AutoCloseable { client.close() }, AutoCloseable { asyncClient.close() }),
        )
    }

    private fun backend(config: AIConfigProperties): Backend {
        val anthropic = config.anthropic
        return when (anthropic.variant) {
            AnthropicVariant.ANTHROPIC -> AnthropicBackend.builder()
                .apiKey(anthropic.apiKey.trim())
                .baseUrl(anthropic.baseUrl.trim().ifBlank { ANTHROPIC_API_URL })
                .build()

            AnthropicVariant.FOUNDRY -> FoundryBackend.builder()
                .apply {
                    val resource = anthropic.foundry.resource.trim()
                    if (resource.isNotBlank()) {
                        resource(resource)
                    } else {
                        baseUrl(anthropic.baseUrl.trim())
                    }
                    when (anthropic.foundry.authentication) {
                        FoundryAuthentication.API_KEY -> apiKey(anthropic.apiKey.trim())
                        FoundryAuthentication.ENTRA_ID -> bearerTokenSupplier(
                            EntraIdTokenSupplier(
                                anthropic.foundry.entraId,
                                restClientBuilder(
                                    settings = HttpClientSettings.defaults()
                                        .withTimeouts(config.timeout, config.timeout),
                                ).build(),
                            )
                        )
                    }
                }
                .build()
        }
    }

    companion object {
        /** Kind of the provider */
        const val KIND = "anthropic"

        /** Endpoint of the Anthropic API */
        const val ANTHROPIC_API_URL = "https://api.anthropic.com"

        private const val PREFIX = "${AIConfigProperties.PREFIX}.anthropic"
        private const val API_KEY = "$PREFIX.api-key"
        private const val BASE_URL = "$PREFIX.base-url"
        private const val MAX_TOKENS = "$PREFIX.max-tokens"
        private const val FOUNDRY_RESOURCE = "$PREFIX.foundry.resource"
        private const val ENTRA_ID = "$PREFIX.foundry.entra-id"
    }
}
