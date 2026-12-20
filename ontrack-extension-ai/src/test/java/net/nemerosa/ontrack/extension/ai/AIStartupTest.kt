package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.mock.MockAIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.anthropic.AnthropicAIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.bedrock.BedrockAIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.openai.OpenAICompatibleAIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The provider is built at startup from the properties, when the assistant is enabled, and only then.
 */
class AIStartupTest {

    /** Not a `@Configuration`: the component scan of the integration tests would pick it up. */
    @EnableConfigurationProperties(AIConfigProperties::class)
    class TestConfig

    private val runner = ApplicationContextRunner()
        .withUserConfiguration(
            TestConfig::class.java,
            AIProviderConfiguration::class.java,
            MockAIProviderFactory::class.java,
        )

    @Test
    fun `Disabled by default - no provider, no factory`() {
        runner.run { context ->
            assertNull(context.startupFailure)
            assertTrue(context.getBeansOfType(AIProvider::class.java).isEmpty(), "No provider")
            assertTrue(context.getBeansOfType(AIProviderFactory::class.java).isEmpty(), "No factory")
        }
    }

    @Test
    fun `Enabled with a complete configuration - the provider is built`() {
        runner
            .withPropertyValues(
                "ontrack.config.extension.ai.enabled=true",
                "ontrack.config.extension.ai.provider=mock",
                "ontrack.config.extension.ai.models=mock-model",
                """ontrack.config.extension.ai.mock.script=[{"text": "Hello"}]""",
            )
            .run { context ->
                assertNull(context.startupFailure)
                assertEquals("mock", context.getBean(AIProvider::class.java).kind)
            }
    }

    @Test
    fun `Enabled with an unknown provider - the startup fails with the reason`() {
        runner
            .withPropertyValues(
                "ontrack.config.extension.ai.enabled=true",
                "ontrack.config.extension.ai.provider=gemini",
                "ontrack.config.extension.ai.models=gemini-pro",
            )
            .run { context ->
                val failure = assertNotNull(context.startupFailure)
                val cause = assertIs<AIConfigurationException>(rootCause(failure))
                assertEquals(
                    "The AI assistant is enabled (ontrack.config.extension.ai.enabled) but its configuration is incomplete:\n" +
                            "- ontrack.config.extension.ai.provider: unknown provider `gemini`. Known providers: mock",
                    cause.message
                )
            }
    }

    @Test
    fun `Enabled with an incomplete configuration - the startup fails with every problem`() {
        runner
            .withPropertyValues(
                "ontrack.config.extension.ai.enabled=true",
                "ontrack.config.extension.ai.provider=mock",
            )
            .run { context ->
                val failure = assertNotNull(context.startupFailure)
                val cause = assertIs<AIConfigurationException>(rootCause(failure))
                assertEquals(
                    "The AI assistant is enabled (ontrack.config.extension.ai.enabled) but its configuration is incomplete:\n" +
                            "- ontrack.config.extension.ai.models lists no model\n" +
                            "- ontrack.config.extension.ai.mock.script or ontrack.config.extension.ai.mock.script-file must be set for the mock provider",
                    cause.message
                )
            }
    }

    /** Every provider kind */
    private val allKinds = runner.withUserConfiguration(
        AnthropicAIProviderFactory::class.java,
        BedrockAIProviderFactory::class.java,
        OpenAICompatibleAIProviderFactory::class.java,
    )

    @Test
    fun `Every kind available - only the one of the configuration is built`() {
        allKinds
            .withPropertyValues(
                "ontrack.config.extension.ai.enabled=true",
                "ontrack.config.extension.ai.provider=openai-compatible",
                "ontrack.config.extension.ai.models=llama3",
                "ontrack.config.extension.ai.openai-compatible.base-url=http://localhost:11434/v1",
            )
            .run { context ->
                assertNull(context.startupFailure)
                val providers = context.getBeansOfType(AIProvider::class.java).values
                assertEquals(listOf("openai-compatible"), providers.map { it.kind })
            }
    }

    @Test
    fun `Claude on Foundry - the variant and the authentication are bound case-insensitively`() {
        allKinds
            .withPropertyValues(
                "ontrack.config.extension.ai.enabled=true",
                "ontrack.config.extension.ai.provider=anthropic",
                "ontrack.config.extension.ai.models=my-claude-deployment",
                "ontrack.config.extension.ai.anthropic.variant=foundry",
                "ontrack.config.extension.ai.anthropic.foundry.resource=my-resource",
                "ontrack.config.extension.ai.anthropic.foundry.authentication=entra-id",
                "ontrack.config.extension.ai.anthropic.foundry.entra-id.tenant-id=my-tenant",
                "ontrack.config.extension.ai.anthropic.foundry.entra-id.client-id=my-client",
                "ontrack.config.extension.ai.anthropic.foundry.entra-id.client-secret=my-secret",
            )
            .run { context ->
                assertNull(context.startupFailure)
                assertEquals("anthropic", context.getBean(AIProvider::class.java).kind)
            }
    }

    @Test
    fun `A missing credential fails the startup, rather than being read from the environment`() {
        allKinds
            .withPropertyValues(
                "ontrack.config.extension.ai.enabled=true",
                "ontrack.config.extension.ai.provider=anthropic",
                "ontrack.config.extension.ai.models=claude-sonnet",
            )
            .run { context ->
                val failure = assertNotNull(context.startupFailure)
                val cause = assertIs<AIConfigurationException>(rootCause(failure))
                assertEquals(
                    "The AI assistant is enabled (ontrack.config.extension.ai.enabled) but its configuration is incomplete:\n" +
                            "- ontrack.config.extension.ai.anthropic.api-key must be set for the anthropic provider",
                    cause.message
                )
            }
    }

    private fun rootCause(error: Throwable): Throwable =
        generateSequence(error) { it.cause }.last()
}
