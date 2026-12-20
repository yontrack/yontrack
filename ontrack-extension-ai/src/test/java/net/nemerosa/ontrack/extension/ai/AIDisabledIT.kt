package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.model.security.Roles
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * With the default properties, the assistant is off: no provider is built, nothing calls a model,
 * and the UI is told it is unavailable.
 */
class AIDisabledIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var applicationContext: ApplicationContext

    @Autowired
    private lateinit var aiService: AIService

    @Test
    fun `No provider nor factory by default`() {
        assertTrue(applicationContext.getBeanNamesForType(AIProvider::class.java).isEmpty(), "No provider")
        assertTrue(applicationContext.getBeanNamesForType(AIProviderFactory::class.java).isEmpty(), "No factory")
    }

    @Test
    fun `Calling the model is refused`() {
        val ex = assertThrows<AIDisabledException> {
            asAdmin {
                aiService.call(AIConversation(systemPrompt = "You help.", messages = listOf(AIUserMessage("Hi"))))
            }
        }
        assertEquals("The AI assistant is not enabled (ontrack.config.extension.ai.enabled).", ex.message)
    }

    @Test
    fun `Enabled is checked before the authorization`() {
        asAccountWithGlobalRole(Roles.GLOBAL_PARTICIPANT) {
            assertThrows<AIDisabledException> {
                aiService.call(AIConversation(systemPrompt = "You help.", messages = listOf(AIUserMessage("Hi"))))
            }
        }
    }

    @Test
    fun `GraphQL - the assistant is unavailable, with no model`() {
        asAdmin {
            run("{ aiAssistant { available models defaultModel } }") { data ->
                val node = data.path("aiAssistant")
                assertEquals(false, node.path("available").asBoolean())
                assertEquals(0, node.path("models").size())
                assertTrue(node.path("defaultModel").isNull)
            }
        }
    }
}
