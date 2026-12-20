package net.nemerosa.ontrack.extension.ai.provider.bedrock

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.AIProviderValidation
import net.nemerosa.ontrack.extension.ai.provider.ConditionalOnAIEnabled
import net.nemerosa.ontrack.extension.ai.provider.springai.AIProviderError
import net.nemerosa.ontrack.extension.ai.provider.springai.AIProviderErrors
import net.nemerosa.ontrack.extension.ai.provider.springai.AIProviderFailure
import net.nemerosa.ontrack.extension.ai.provider.springai.SpringAIProvider
import org.springframework.ai.bedrock.converse.BedrockChatOptions
import org.springframework.ai.bedrock.converse.BedrockProxyChatModel
import org.springframework.stereotype.Component
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider
import software.amazon.awssdk.awscore.exception.AwsServiceException
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException
import software.amazon.awssdk.core.exception.ApiCallTimeoutException
import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.http.apache.ApacheHttpClient
import software.amazon.awssdk.http.nio.netty.NettyNioAsyncHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient
import java.net.URI

/**
 * The `bedrock` provider kind: Amazon Bedrock, through the Converse API of Spring AI's Bedrock
 * module.
 *
 * Both AWS clients are built here, with the region of the configuration - never the `AWS_REGION`
 * of the environment - and the standard AWS credentials chain, which is what makes instance roles,
 * web identities (EKS) and environment credentials work. The HTTP clients are the AWS SDK's own:
 * Apache for the calls, Netty for the asynchronous client which Spring AI requires and which is never
 * used (no streaming). They take the timeout, and the proxy settings of the JVM.
 */
@Component
@ConditionalOnAIEnabled
class BedrockAIProviderFactory : AIProviderFactory {

    override val kind: String = KIND

    override fun validate(config: AIConfigProperties): List<String> =
        AIProviderValidation.common(config) + listOfNotNull(
            AIProviderValidation.required(KIND, REGION, config.bedrock.region),
            AIProviderValidation.url(ENDPOINT, config.bedrock.endpoint),
            AIProviderValidation.positive(MAX_TOKENS, config.bedrock.maxTokens),
        )

    override fun create(config: AIConfigProperties): AIProvider {
        val properties = config.bedrock
        val region = Region.of(properties.region.trim())
        val credentials = DefaultCredentialsProvider.builder().build()
        val endpoint = properties.endpoint.trim().takeIf { it.isNotBlank() }?.let { URI(it) }
        val overrideConfiguration = ClientOverrideConfiguration.builder()
            .apiCallTimeout(config.timeout)
            .retryStrategy(
                AwsRetryStrategy.standardRetryStrategy().toBuilder()
                    .maxAttempts(config.maxRetries + 1)
                    .build()
            )
            .build()
        val client = BedrockRuntimeClient.builder()
            .region(region)
            .credentialsProvider(credentials)
            .httpClientBuilder(ApacheHttpClient.builder().socketTimeout(config.timeout))
            .overrideConfiguration(overrideConfiguration)
            .apply { endpoint?.let { endpointOverride(it) } }
            .build()
        val asyncClient = BedrockRuntimeAsyncClient.builder()
            .region(region)
            .credentialsProvider(credentials)
            .httpClientBuilder(NettyNioAsyncHttpClient.builder().readTimeout(config.timeout))
            .overrideConfiguration(overrideConfiguration)
            .apply { endpoint?.let { endpointOverride(it) } }
            .build()
        val chatModel = BedrockProxyChatModel.builder()
            .bedrockRuntimeClient(client)
            .bedrockRuntimeAsyncClient(asyncClient)
            .options(BedrockChatOptions.builder().maxTokens(properties.maxTokens).build())
            .build()
        return SpringAIProvider(
            kind = KIND,
            chatModel = chatModel,
            optionsFactory = { model, tools, outputSchema ->
                BedrockChatOptions.builder()
                    .model(model)
                    .maxTokens(properties.maxTokens)
                    .toolCallbacks(tools)
                    .apply { outputSchema?.let { outputSchema(it) } }
                    .build()
            },
            errors = AIProviderErrors(KIND) { error -> classify(error) },
            resources = listOf(client, asyncClient, credentials),
        )
    }

    private fun classify(error: Throwable): AIProviderError? = when (error) {
        is AwsServiceException -> {
            val status = error.statusCode().takeIf { it > 0 }
            val code = error.awsErrorDetails()?.errorCode()
            when {
                code == "ResourceNotFoundException" ->
                    AIProviderError(status, AIProviderFailure.UNKNOWN_MODEL)

                code == "ValidationException" && error.awsErrorDetails()?.errorMessage()
                    ?.contains("model identifier", ignoreCase = true) == true ->
                    AIProviderError(status, AIProviderFailure.UNKNOWN_MODEL)

                code == "ThrottlingException" || code == "ServiceQuotaExceededException" ->
                    AIProviderError(status, AIProviderFailure.RATE_LIMIT)

                code == "ModelTimeoutException" ->
                    AIProviderError(status, AIProviderFailure.TIMEOUT)

                else -> AIProviderError(status)
            }
        }

        is ApiCallTimeoutException, is ApiCallAttemptTimeoutException ->
            AIProviderError(null, AIProviderFailure.TIMEOUT)

        // No credentials found by the chain
        is SdkClientException if error.message?.contains("Unable to load credentials") == true ->
            AIProviderError(null, AIProviderFailure.AUTHENTICATION)

        else -> null
    }

    companion object {
        /** Kind of the provider */
        const val KIND = "bedrock"

        private const val PREFIX = "${AIConfigProperties.PREFIX}.bedrock"
        private const val REGION = "$PREFIX.region"
        private const val ENDPOINT = "$PREFIX.endpoint"
        private const val MAX_TOKENS = "$PREFIX.max-tokens"
    }
}
