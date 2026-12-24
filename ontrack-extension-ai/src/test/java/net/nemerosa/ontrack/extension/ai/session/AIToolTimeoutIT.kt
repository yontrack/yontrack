package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.ReadOnlyStatus
import net.nemerosa.ontrack.model.security.Roles
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * The timeout of the tool calls (#2276), on the `mock` provider and [TestBlockingAITool], which
 * never returns by itself.
 *
 * The script: one call to `test_blocking`, then a final answer.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-timeout",
        "ontrack.config.extension.ai.tool-timeout=1",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=[" +
                """{"toolCalls": [{"id": "c1", "name": "test_blocking", "arguments": {}}]}, """ +
                """{"text": "Answered without it."}""" +
                "]",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AIToolTimeoutIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var blockingTool: TestBlockingAITool

    @Autowired
    private lateinit var toolExecutor: AIToolExecutor

    @Autowired
    private lateinit var assistant: TestAIToolsAssistantDefinition

    @AfterEach
    fun release() {
        blockingTool.reset()
    }

    private fun owner(): Account = asAdmin {
        doCreateAccountWithProjectRole(project(), Roles.PROJECT_OWNER).also { account ->
            accountService.saveGlobalPermission(
                PermissionTargetType.ACCOUNT,
                account.id(),
                PermissionInput(AIRoleContributor.AI_ASSISTANT_USER),
            )
        }
    }

    @Test
    fun `A tool call which never returns is answered with a timeout, and the turn carries on`() {
        val owner = owner()
        asFixedAccount(owner) {
            val session = sessionService.startSession(TestAIToolsAssistantDefinition.ID)
            sessionService.sendMessage(session.id, "Hello")
            var idle: AIAssistantSession? = null
            waitUntil("Session idle", interval = 200.milliseconds, timeout = 60.seconds) {
                idle = sessionService.findSession(session.id)
                idle?.state == AIAssistantSessionState.IDLE
            }
            assertEquals(1, idle?.completedTurn)
            val steps = sessionService.getSteps(session.id)
            assertEquals(
                listOf("USER_MESSAGE", "MODEL_REPLY", "TOOL_RESULTS", "MODEL_REPLY"),
                steps.map { it.kind.name },
            )
            val result = steps[2].toolResults.single()
            assertEquals("c1", result.toolCallId)
            assertEquals(
                "The tool `test_blocking` did not answer within 1 second. " +
                        "Call it with a narrower input, or answer without it.",
                result.content.parseAsJson().path("error").asString(),
            )
            assertEquals("Answered without it.", steps.last().text)
        }
        // The tool ran as the owner, read-only, and was interrupted
        assertEquals(owner.id(), blockingTool.account)
        assertEquals(ReadOnlyStatus.NARROWED, blockingTool.readOnly)
        waitUntil("Tool interrupted", interval = 100.milliseconds, timeout = 10.seconds) {
            blockingTool.interrupted
        }
    }

    @Test
    fun `The engine interrupted while a tool runs is interrupted, and the tool too`() {
        val call = AIToolCall("c1", "test_blocking", "{}".parseAsJson())
        val outcome = CompletableFuture<Throwable?>()
        val waiting = Thread.ofPlatform().start {
            try {
                toolExecutor.execute(assistant, call, "s-1")
                outcome.complete(null)
            } catch (any: Throwable) {
                outcome.complete(any)
            }
        }
        assertTrue(blockingTool.started.await(10, TimeUnit.SECONDS), "Tool started")
        waiting.interrupt()
        assertIs<InterruptedException>(outcome.get(10, TimeUnit.SECONDS))
        waitUntil("Tool interrupted", interval = 100.milliseconds, timeout = 10.seconds) {
            blockingTool.interrupted
        }
    }
}
