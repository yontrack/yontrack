package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.ConditionalOnAIEnabled
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * The provider of the assistant, built at startup when the assistant is enabled. An incomplete
 * configuration, or an unknown provider, fails the startup.
 */
@Configuration
@ConditionalOnAIEnabled
class AIProviderConfiguration {

    private val logger = LoggerFactory.getLogger(AIProviderConfiguration::class.java)

    @Bean
    fun aiProvider(config: AIConfigProperties, factories: List<AIProviderFactory>): AIProvider {
        val provider = AIConfigValidation.createProvider(config, factories)
        // Kind and models only: never an endpoint nor a credential
        logger.info(
            "AI assistant enabled: provider {}, models {}, default model {}",
            provider.kind,
            AIConfigValidation.allowedModels(config),
            AIConfigValidation.defaultModel(config),
        )
        return provider
    }
}
