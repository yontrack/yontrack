package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.model.security.Account
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * The guardrails of the engine, on the `mock` provider: the preamble, the maximum length of a
 * message and of a reply.
 *
 * The script: a long reply calling `test_echo` with a long text, then a long final answer.
 *
 * Whether the model declines what is outside the scope of an assistant cannot be tested against
 * the mock: it is left to the preamble and to the provider.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-guarded",
        "ontrack.config.extension.ai.max-message-length=20",
        "ontrack.config.extension.ai.max-reply-length=10",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=[" +
                """{"text": "Let me echo this text.", "toolCalls": [{"id": "c1", "name": "test_echo", "arguments": {"text": "A text longer than ten"}}]}, """ +
                """{"text": "Here is the echo."}""" +
                "]",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AIAssistantGuardrailsIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var definitions: List<AIAssistantDefinition>

    @Autowired
    private lateinit var assistant: TestAIToolsAssistantDefinition

    @Autowired
    private lateinit var recorder: TestRecordingAIProvider

    private fun assistantUser(): Account = asAdmin { doCreateAccountWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER) }

    private fun waitForIdle(sessionId: String) {
        waitUntil("Session $sessionId idle", interval = 200.milliseconds, timeout = 60.seconds) {
            sessionService.findSession(sessionId)?.state == AIAssistantSessionState.IDLE
        }
    }

    @Test
    fun `Every assistant has a scope, quoted by the preamble which starts its system prompt`() {
        assertTrue(definitions.any { it.id == "widget-designer" }, "The widget designer is registered")
        definitions.forEach { definition ->
            assertTrue(definition.scope.isNotBlank(), "Scope of ${definition.id}")
            assertTrue(
                AIAssistantGuardrails.systemPrompt(definition, contextPrompt = null)
                    .startsWith(AIAssistantGuardrails.preamble(definition.scope)),
                "Preamble of ${definition.id}"
            )
        }
    }

    @Test
    fun `The engine sends the preamble, a long reply is cut, the tool calls are not`() {
        asFixedAccount(assistantUser()) {
            val context = AIAssistantSessionContext("test-draft", "guarded")
            val session = sessionService.startSession(TestAIToolsAssistantDefinition.ID, context = context)
            recorder.conversations.clear()
            sessionService.sendMessage(session.id, "Echo something")
            waitForIdle(session.id)
            // The system prompt sent to the model starts with the preamble
            val expectedPrompt = AIAssistantGuardrails.systemPrompt(assistant, assistant.contextPrompt(context))
            assertEquals(2, recorder.conversations.size)
            recorder.conversations.forEach {
                assertEquals(expectedPrompt, it.systemPrompt)
            }
            // The replies are cut, not the arguments of the tool calls
            val replies = sessionService.getSteps(session.id).filter { it.kind == AIAssistantSessionStepKind.MODEL_REPLY }
            assertEquals(
                listOf(
                    "Let me ech … [Cut: the reply exceeded 10 characters]",
                    "Here is th … [Cut: the reply exceeded 10 characters]",
                ),
                replies.map { it.text }
            )
            assertEquals("A text longer than ten", replies.first().toolCalls.single().arguments.path("text").asString())
        }
    }

    @Test
    fun `A message too long is refused before anything is stored or sent`() {
        asFixedAccount(assistantUser()) {
            val session = sessionService.startSession(TestAIToolsAssistantDefinition.ID)
            recorder.conversations.clear()
            val ex = assertThrows<AIAssistantSessionInputException> {
                sessionService.sendMessage(session.id, "This message is longer than twenty characters")
            }
            assertEquals("A message is limited to 20 characters.", ex.message)
            assertEquals(emptyList(), sessionService.getSteps(session.id))
            assertEquals(0, sessionService.findSession(session.id)?.lastTurn)
            assertTrue(recorder.conversations.isEmpty(), "The model is not called")
            // A message at the limit is accepted
            sessionService.sendMessage(session.id, "a".repeat(20))
            waitForIdle(session.id)
            assertEquals(1, sessionService.findSession(session.id)?.completedTurn)
        }
    }
}
