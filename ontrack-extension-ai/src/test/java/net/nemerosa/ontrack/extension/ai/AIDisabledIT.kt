package net.nemerosa.ontrack.extension.ai

import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionContext
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionService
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

    @Autowired
    private lateinit var aiAssistantSessionService: AIAssistantSessionService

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
    fun `The entry points of the sessions are refused`() {
        asAdmin {
            assertThrows<AIDisabledException> { aiAssistantSessionService.startSession("test") }
            assertThrows<AIDisabledException> { aiAssistantSessionService.sendMessage("any", "Hi") }
            assertThrows<AIDisabledException> { aiAssistantSessionService.findSession("any") }
            assertThrows<AIDisabledException> { aiAssistantSessionService.getSteps("any") }
            assertThrows<AIDisabledException> { aiAssistantSessionService.findSessions() }
            assertThrows<AIDisabledException> { aiAssistantSessionService.hasExpiredSession(AIAssistantSessionContext(type = "test-context", id = "x")) }
            assertThrows<AIDisabledException> { aiAssistantSessionService.deleteSession("any") }
        }
    }

    @Test
    fun `GraphQL - starting a session is refused`() {
        asAdmin {
            run(
                """mutation { startAIAssistantSession(input: {assistant: "test"}) { errors { message } session { id } } }"""
            ) { data ->
                val payload = data.path("startAIAssistantSession")
                assertEquals(
                    "The AI assistant is not enabled (ontrack.config.extension.ai.enabled).",
                    payload.path("errors").path(0).path("message").asString()
                )
                assertTrue(payload.path("session").isNull)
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
