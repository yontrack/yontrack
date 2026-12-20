package net.nemerosa.ontrack.extension.ai.provider.openai

import com.openai.client.OpenAIClientAsyncImpl
import com.openai.client.OpenAIClientImpl
import com.openai.core.ClientOptions
import com.openai.core.Timeout
import com.openai.errors.OpenAIServiceException
import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.AIProviderValidation
import net.nemerosa.ontrack.extension.ai.provider.ConditionalOnAIEnabled
import net.nemerosa.ontrack.extension.ai.provider.springai.AIProviderError
import net.nemerosa.ontrack.extension.ai.provider.springai.AIProviderErrors
import net.nemerosa.ontrack.extension.ai.provider.springai.AIProviderFailure
import net.nemerosa.ontrack.extension.ai.provider.springai.SpringAIProvider
import org.springframework.ai.openai.OpenAiChatModel
import org.springframework.ai.openai.OpenAiChatOptions
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient
import org.springframework.stereotype.Component

/**
 * The `openai-compatible` provider kind: any Chat Completions API, given a base URL and an optional
 * key, through Spring AI's OpenAI module - OpenAI, Azure/Foundry OpenAI (its `/openai/v1`
 * endpoint), OpenRouter, LiteLLM, vLLM, Ollama.
 *
 * The client of the OpenAI SDK is built here, never by `OpenAiSetup`, which would read
 * `OPENAI_API_KEY`, `OPENAI_BASE_URL` and the Azure variables from the environment, and guess the
 * provider from the URL. The HTTP client is Spring AI's OkHttp one: it takes the timeout, and uses
 * the proxy settings of the JVM, as no proxy is given to it.
 */
@Component
@ConditionalOnAIEnabled
class OpenAICompatibleAIProviderFactory : AIProviderFactory {

    override val kind: String = KIND

    override fun validate(config: AIConfigProperties): List<String> =
        AIProviderValidation.common(config) + listOfNotNull(
            AIProviderValidation.required(KIND, BASE_URL, config.openaiCompatible.baseUrl),
            AIProviderValidation.url(BASE_URL, config.openaiCompatible.baseUrl),
        )

    override fun create(config: AIConfigProperties): AIProvider {
        val properties = config.openaiCompatible
        val timeout = Timeout.builder().request(config.timeout).read(config.timeout).build()
        val apiKey = properties.apiKey.trim()
        val httpClient = SpringAiOpenAiHttpClient.builder()
            .timeout(timeout)
            .apply {
                if (apiKey.isBlank()) {
                    // The SDK requires a key: for a server which needs none, no Authorization header is sent
                    interceptor { chain ->
                        chain.proceed(chain.request().newBuilder().removeHeader("Authorization").build())
                    }
                }
            }
            .build()
        val clientOptions = ClientOptions.builder()
            .httpClient(httpClient)
            .baseUrl(properties.baseUrl.trim().trimEnd('/'))
            .apiKey(apiKey.ifBlank { NO_KEY })
            .timeout(timeout)
            .maxRetries(config.maxRetries)
            .build()
        // Both clients built here: given none, the model builder would build them from the environment
        val client = OpenAIClientImpl(clientOptions)
        val asyncClient = OpenAIClientAsyncImpl(clientOptions)
        val chatModel = OpenAiChatModel.builder()
            .openAiClient(client)
            .openAiClientAsync(asyncClient)
            .options(OpenAiChatOptions.builder().build())
            .build()
        return SpringAIProvider(
            kind = KIND,
            chatModel = chatModel,
            optionsFactory = { model, tools, outputSchema ->
                OpenAiChatOptions.builder()
                    .model(model)
                    .toolCallbacks(tools)
                    .apply { outputSchema?.let { outputSchema(it) } }
                    .build()
            },
            errors = AIProviderErrors(KIND) { error ->
                (error as? OpenAIServiceException)?.let { classify(it) }
            },
            resources = listOf(AutoCloseable { client.close() }, AutoCloseable { asyncClient.close() }),
        )
    }

    /**
     * The status says it all, but for an unknown model, which OpenAI, Ollama and vLLM answer with a
     * 404, and LiteLLM and OpenRouter with a 400 saying so.
     */
    private fun classify(error: OpenAIServiceException): AIProviderError {
        val status = error.statusCode()
        return if (status == 400 && isUnknownModel(error)) {
            AIProviderError(status, AIProviderFailure.UNKNOWN_MODEL)
        } else {
            AIProviderError(status)
        }
    }

    private fun isUnknownModel(error: OpenAIServiceException): Boolean =
        error.code().orElse(null) == "model_not_found" ||
                UNKNOWN_MODEL_MESSAGE.containsMatchIn(error.message ?: "")

    companion object {
        /** Kind of the provider */
        const val KIND = "openai-compatible"

        /** Placeholder for the key the SDK requires, never sent */
        private const val NO_KEY = "no-key"

        private const val BASE_URL = "${AIConfigProperties.PREFIX}.openai-compatible.base-url"

        private val UNKNOWN_MODEL_MESSAGE =
            Regex("invalid model|not a valid model|model .*(not found|does not exist)", RegexOption.IGNORE_CASE)
    }
}
