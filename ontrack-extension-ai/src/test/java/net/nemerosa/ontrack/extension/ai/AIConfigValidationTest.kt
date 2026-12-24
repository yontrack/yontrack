package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.AIReply
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AIConfigValidationTest {

    /** A provider kind whose own options are checked through `mock.script`, for the test. */
    private class TestFactory(override val kind: String = "test") : AIProviderFactory {
        override fun validate(config: AIConfigProperties): List<String> =
            if (config.mock.script == "bad") {
                listOf("test option is wrong")
            } else {
                emptyList()
            }

        override fun create(config: AIConfigProperties): AIProvider = object : AIProvider {
            override val kind: String = this@TestFactory.kind
            override fun call(model: String, conversation: AIConversation) = AIReply(text = "ok")
        }
    }

    private val factories = listOf(TestFactory("test"), TestFactory("other"))

    private fun config(
        provider: String = "test",
        models: List<String> = listOf("model-a"),
        defaultModel: String = "",
    ) = AIConfigProperties().apply {
        enabled = true
        this.provider = provider
        this.models = models
        this.defaultModel = defaultModel
    }

    @Test
    fun `A complete configuration builds the provider of its kind`() {
        val provider = AIConfigValidation.createProvider(config(provider = "other"), factories)
        assertEquals("other", provider.kind)
    }

    @Test
    fun `No provider is a startup failure`() {
        val ex = assertThrows<AIConfigurationException> {
            AIConfigValidation.createProvider(config(provider = ""), factories)
        }
        assertEquals(
            "The AI assistant is enabled (ontrack.config.extension.ai.enabled) but its configuration is incomplete:\n" +
                    "- ontrack.config.extension.ai.provider is not set. Known providers: other, test",
            ex.message
        )
    }

    @Test
    fun `An unknown provider is a startup failure naming the known ones`() {
        val ex = assertThrows<AIConfigurationException> {
            AIConfigValidation.createProvider(config(provider = "gemini"), factories)
        }
        assertTrue(
            ex.message!!.contains("- ontrack.config.extension.ai.provider: unknown provider `gemini`. Known providers: other, test"),
            ex.message
        )
    }

    @Test
    fun `No model is a startup failure`() {
        val problems = AIConfigValidation.validate(config(models = emptyList()), factories)
        assertEquals(listOf("ontrack.config.extension.ai.models lists no model"), problems)
    }

    @Test
    fun `The only model is the default one`() {
        val config = config(models = listOf("model-a"), defaultModel = "")
        assertEquals(emptyList(), AIConfigValidation.validate(config, factories))
        assertEquals("model-a", AIConfigValidation.defaultModel(config))
    }

    @Test
    fun `Several models need a default one`() {
        val problems = AIConfigValidation.validate(config(models = listOf("model-a", "model-b")), factories)
        assertEquals(
            listOf("ontrack.config.extension.ai.default-model is not set, and ontrack.config.extension.ai.models lists several models"),
            problems
        )
    }

    @Test
    fun `The default model must be an allowed one`() {
        val problems = AIConfigValidation.validate(
            config(models = listOf("model-a", "model-b"), defaultModel = "model-c"),
            factories
        )
        assertEquals(
            listOf("ontrack.config.extension.ai.default-model `model-c` is not one of ontrack.config.extension.ai.models"),
            problems
        )
    }

    @Test
    fun `An explicit default model among several`() {
        val config = config(models = listOf("model-a", "model-b"), defaultModel = "model-b")
        assertEquals(emptyList(), AIConfigValidation.validate(config, factories))
        assertEquals("model-b", AIConfigValidation.defaultModel(config))
    }

    @Test
    fun `Blank model names are ignored`() {
        val config = config(models = listOf(" ", "model-a"))
        assertEquals(emptyList(), AIConfigValidation.validate(config, factories))
        assertEquals(listOf("model-a"), AIConfigValidation.allowedModels(config))
    }

    @Test
    fun `The problems of the provider kind are reported with the general ones`() {
        val config = config(models = emptyList()).apply { mock.script = "bad" }
        val ex = assertThrows<AIConfigurationException> {
            AIConfigValidation.createProvider(config, factories)
        }
        assertTrue(ex.message!!.contains("- ontrack.config.extension.ai.models lists no model\n- test option is wrong"), ex.message)
    }

    @Test
    fun `The maximum size of a tool result must be positive`() {
        val config = config().apply { toolResultMaxSize = 0 }
        assertEquals(
            listOf("ontrack.config.extension.ai.tool-result-max-size must be positive"),
            AIConfigValidation.validate(config, factories)
        )
    }

    @Test
    fun `The maximum lengths of a message and of a reply must be positive`() {
        val config = config().apply {
            maxMessageLength = 0
            maxReplyLength = -1
        }
        assertEquals(
            listOf(
                "ontrack.config.extension.ai.max-message-length must be positive",
                "ontrack.config.extension.ai.max-reply-length must be positive",
            ),
            AIConfigValidation.validate(config, factories)
        )
    }

    @Test
    fun `The maximum lengths of a message and of a reply default to 4000 characters`() {
        val config = AIConfigProperties()
        assertEquals(4000, config.maxMessageLength)
        assertEquals(4000, config.maxReplyLength)
    }

    @Test
    fun `The caps must be positive, and the retention at least one day`() {
        val config = config().apply {
            maxTurnsPerSession = 0
            maxToolCallsPerTurn = -1
            maxTokensPerTurn = 0
            dailyTokenBudget = 0
            sessionRetention = java.time.Duration.ofHours(12)
        }
        assertEquals(
            listOf(
                "ontrack.config.extension.ai.max-turns-per-session must be positive",
                "ontrack.config.extension.ai.max-tool-calls-per-turn must be positive",
                "ontrack.config.extension.ai.max-tokens-per-turn must be positive",
                "ontrack.config.extension.ai.daily-token-budget must be positive",
                "ontrack.config.extension.ai.session-retention must be at least one day",
            ),
            AIConfigValidation.validate(config, factories)
        )
    }

    @Test
    fun `The timeout of a tool call must be positive`() {
        listOf(java.time.Duration.ZERO, java.time.Duration.ofSeconds(-1)).forEach { timeout ->
            val config = config().apply { toolTimeout = timeout }
            assertEquals(
                listOf("ontrack.config.extension.ai.tool-timeout must be positive"),
                AIConfigValidation.validate(config, factories)
            )
        }
    }

    @Test
    fun `The timeout of a tool call defaults to 30 seconds`() {
        assertEquals(java.time.Duration.ofSeconds(30), AIConfigProperties().toolTimeout)
    }

    @Test
    fun `The default caps are valid`() {
        val config = config()
        assertEquals(emptyList(), AIConfigValidation.validate(config, factories))
        assertEquals(java.time.Duration.ofDays(30), config.sessionRetention)
    }
}
