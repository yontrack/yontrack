package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.DAILY_TOKEN_BUDGET
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.DEFAULT_MODEL
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.MAX_MESSAGE_LENGTH
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.MAX_REPLY_LENGTH
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.MAX_TOKENS_PER_TURN
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.MAX_TOOL_CALLS_PER_TURN
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.MAX_TURNS_PER_SESSION
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.MODELS
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.PROVIDER
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.SESSION_RETENTION
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.TOOL_RESULT_MAX_SIZE
import net.nemerosa.ontrack.extension.ai.AIConfigProperties.Companion.TOOL_TIMEOUT
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import java.time.Duration

/**
 * Checks of the static configuration of the assistant, and the building of its provider.
 *
 * Every message names the property at fault and never contains the value of a secret.
 */
object AIConfigValidation {

    /**
     * Checks the configuration and builds the provider it names.
     *
     * @param config Configuration of the assistant, enabled
     * @param factories Every provider factory
     * @return The provider
     * @throws AIConfigurationException When the configuration is incomplete or names an unknown provider
     */
    fun createProvider(config: AIConfigProperties, factories: List<AIProviderFactory>): AIProvider {
        val problems = validate(config, factories)
        if (problems.isNotEmpty()) {
            throw AIConfigurationException(problems)
        }
        return factory(config, factories)!!.create(config)
    }

    /**
     * Checks the configuration.
     *
     * @return What is missing or wrong, one message per problem. Empty when the configuration is complete.
     */
    fun validate(config: AIConfigProperties, factories: List<AIProviderFactory>): List<String> {
        val problems = mutableListOf<String>()
        val known = factories.map { it.kind }.sorted().joinToString(", ")
        val factory = factory(config, factories)
        if (config.provider.isBlank()) {
            problems += "$PROVIDER is not set. Known providers: $known"
        } else if (factory == null) {
            problems += "$PROVIDER: unknown provider `${config.provider}`. Known providers: $known"
        }
        val models = allowedModels(config)
        val defaultModel = config.defaultModel.trim()
        if (models.isEmpty()) {
            problems += "$MODELS lists no model"
        } else if (defaultModel.isBlank() && models.size > 1) {
            problems += "$DEFAULT_MODEL is not set, and $MODELS lists several models"
        } else if (defaultModel.isNotBlank() && defaultModel !in models) {
            problems += "$DEFAULT_MODEL `$defaultModel` is not one of $MODELS"
        }
        if (config.toolResultMaxSize <= 0) {
            problems += "$TOOL_RESULT_MAX_SIZE must be positive"
        }
        if (config.toolTimeout <= Duration.ZERO) {
            problems += "$TOOL_TIMEOUT must be positive"
        }
        if (config.maxMessageLength <= 0) {
            problems += "$MAX_MESSAGE_LENGTH must be positive"
        }
        if (config.maxReplyLength <= 0) {
            problems += "$MAX_REPLY_LENGTH must be positive"
        }
        if (config.maxTurnsPerSession <= 0) {
            problems += "$MAX_TURNS_PER_SESSION must be positive"
        }
        if (config.maxToolCallsPerTurn <= 0) {
            problems += "$MAX_TOOL_CALLS_PER_TURN must be positive"
        }
        if (config.maxTokensPerTurn <= 0) {
            problems += "$MAX_TOKENS_PER_TURN must be positive"
        }
        if (config.dailyTokenBudget <= 0) {
            problems += "$DAILY_TOKEN_BUDGET must be positive"
        }
        if (config.sessionRetention < Duration.ofDays(1)) {
            problems += "$SESSION_RETENTION must be at least one day"
        }
        if (factory != null) {
            problems += factory.validate(config)
        }
        return problems
    }

    /**
     * The allowed models, without the blank names.
     */
    fun allowedModels(config: AIConfigProperties): List<String> =
        config.models.map { it.trim() }.filter { it.isNotBlank() }

    /**
     * The default model of a valid configuration: the one set, or else the only allowed one.
     */
    fun defaultModel(config: AIConfigProperties): String =
        config.defaultModel.trim().ifBlank { allowedModels(config).single() }

    private fun factory(config: AIConfigProperties, factories: List<AIProviderFactory>): AIProviderFactory? =
        factories.find { it.kind == config.provider.trim() }
}
