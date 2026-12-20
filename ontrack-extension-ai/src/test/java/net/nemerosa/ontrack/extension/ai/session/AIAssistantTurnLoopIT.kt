package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.ReadOnlyStatus
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Project
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * The turn loop, on the `mock` provider and the tools of [TestAIToolsAssistantDefinition].
 *
 * The script, the same for every session:
 *
 * - turn 1: one call to `test_echo` ("one"), then another ("two"), then a final answer;
 * - turn 2: five calls at once - a failing tool, a tool the assistant does not list, an invalid
 *   input, a write, a result too big - then a final answer.
 *
 * The turns are processed synchronously, as in [AIAssistantSessionIT]. Not transactional.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-tools",
        "ontrack.config.extension.ai.tool-result-max-size=200",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=[" +
                """{"text": "Let me look.", "toolCalls": [{"id": "c1", "name": "test_echo", "arguments": {"text": "one"}}], "usage": {"inputTokens": 10, "outputTokens": 1}}, """ +
                """{"toolCalls": [{"id": "c2", "name": "test_echo", "arguments": {"text": "two"}}], "usage": {"inputTokens": 20, "outputTokens": 2}}, """ +
                """{"text": "Done.", "usage": {"inputTokens": 30, "outputTokens": 3}}, """ +
                """{"toolCalls": [""" +
                """{"id": "c3", "name": "test_failing", "arguments": {}}, """ +
                """{"id": "c4", "name": "test_unlisted", "arguments": {}}, """ +
                """{"id": "c5", "name": "test_echo", "arguments": {"wrong": 1}}, """ +
                """{"id": "c6", "name": "test_write", "arguments": {}}, """ +
                """{"id": "c7", "name": "test_big", "arguments": {}}""" +
                """]}, """ +
                """{"text": "Checked."}""" +
                "]",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AIAssistantTurnLoopIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var repository: AIAssistantSessionRepository

    @Autowired
    private lateinit var queueProcessor: AIAssistantSessionQueueProcessor

    @Autowired
    private lateinit var echoTool: TestEchoAITool

    @Autowired
    private lateinit var writingTool: TestWritingAITool

    @Autowired
    private lateinit var unlistedTool: TestUnlistedAITool

    @Autowired
    private lateinit var assistant: TestAIToolsAssistantDefinition

    @AfterEach
    fun openGate() {
        echoTool.gate?.countDown()
        echoTool.gate = null
        echoTool.gatedText = null
    }

    /**
     * Owner of the sessions: owner of the project, which it may write outside the assistant.
     */
    private fun owner(project: Project): Account = asAdmin {
        doCreateAccountWithProjectRole(project, Roles.PROJECT_OWNER).also { account ->
            accountService.saveGlobalPermission(
                PermissionTargetType.ACCOUNT,
                account.id(),
                PermissionInput(AIRoleContributor.AI_ASSISTANT_USER),
            )
        }
    }

    private fun startSession(context: AIAssistantSessionContext? = null): AIAssistantSession =
        sessionService.startSession(TestAIToolsAssistantDefinition.ID, context = context)

    private fun waitForIdle(sessionId: String): AIAssistantSession {
        var session: AIAssistantSession? = null
        waitUntil("Session $sessionId idle", interval = 200.milliseconds, timeout = 120.seconds) {
            session = sessionService.findSession(sessionId)
            session?.state == AIAssistantSessionState.IDLE
        }
        return session!!
    }

    private fun AIAssistantSessionStep.summary(): String = when (kind) {
        AIAssistantSessionStepKind.MODEL_REPLY ->
            "$turn $kind ${text ?: "-"} ${toolCalls.joinToString(",") { "${it.id}:${it.name}" }}".trim()

        AIAssistantSessionStepKind.TOOL_RESULTS ->
            "$turn $kind ${toolResults.joinToString(",") { "${it.toolCallId}:${it.content}" }}"

        else -> "$turn $kind $text"
    }

    @Test
    fun `A turn with two tool calls, run as the owner, read-only`() {
        val project = asAdmin { project() }
        val owner = owner(project)
        asFixedAccount(owner) {
            val session = startSession(AIAssistantSessionContext("test-draft", "d-1"))
            sessionService.sendMessage(session.id, "Hello")
            val idle = waitForIdle(session.id)
            assertEquals(1, idle.completedTurn)
            assertEquals(66, idle.totalTokens, "Tokens of the three calls")
            assertEquals(
                listOf(
                    "1 USER_MESSAGE Hello",
                    "1 MODEL_REPLY Let me look. c1:test_echo",
                    """1 TOOL_RESULTS c1:{"echo":"one"}""",
                    "1 MODEL_REPLY - c2:test_echo",
                    """1 TOOL_RESULTS c2:{"echo":"two"}""",
                    "1 MODEL_REPLY Done.",
                ),
                sessionService.getSteps(session.id).map { it.summary() }
            )
        }
        // The tools ran as the owner, narrowed to read-only
        assertEquals(ReadOnlyStatus.NARROWED, echoTool.runs["one"])
        assertEquals(ReadOnlyStatus.NARROWED, echoTool.runs["two"])
        // The hook got the context of the session
        assertTrue(AIAssistantSessionContext("test-draft", "d-1") in assistant.contexts)
    }

    @Test
    fun `The steps are visible, in order, while the turn runs`() {
        val project = asAdmin { project() }
        val owner = owner(project)
        val session = asFixedAccount(owner) { startSession() }
        val gate = CountDownLatch(1)
        echoTool.gatedText = "two"
        echoTool.gate = gate
        val executor = Executors.newSingleThreadExecutor()
        try {
            val sending = executor.submit {
                asFixedAccount(owner) { sessionService.sendMessage(session.id, "Hello") }
            }
            asFixedAccount(owner) {
                // The second tool call is running: everything before it is stored
                waitUntil("Second tool call running", interval = 100.milliseconds, timeout = 120.seconds) {
                    sessionService.getSteps(session.id).size >= 4
                }
                assertEquals(
                    listOf(
                        "1 USER_MESSAGE Hello",
                        "1 MODEL_REPLY Let me look. c1:test_echo",
                        """1 TOOL_RESULTS c1:{"echo":"one"}""",
                        "1 MODEL_REPLY - c2:test_echo",
                    ),
                    sessionService.getSteps(session.id).map { it.summary() }
                )
                assertEquals(AIAssistantSessionState.RUNNING, sessionService.findSession(session.id)?.state)
                gate.countDown()
                sending.get(120, TimeUnit.SECONDS)
                waitForIdle(session.id)
                assertEquals(6, sessionService.getSteps(session.id).size)
            }
        } finally {
            gate.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun `A turn interrupted between a tool call and its result resumes with the tool`() {
        val owner = owner(asAdmin { project() })
        asFixedAccount(owner) {
            val session = startSession()
            // A message, and the first reply of the model, stored before the processing was lost
            repository.addUserMessage(session.id, "Hello", Time.now())
            repository.addTurnStep(
                sessionId = session.id,
                turn = 1,
                kind = AIAssistantSessionStepKind.MODEL_REPLY,
                time = Time.now(),
                text = "Let me look.",
                data = AIAssistantSessionStepData(
                    toolCalls = listOf(AIToolCall("c1", "test_echo", """{"text": "one"}""".parseAsJson()))
                ),
                completes = false,
            )

            // Redelivered twice
            queueProcessor.process(AIAssistantSessionQueuePayload(session.id), queueMetadata = null)
            queueProcessor.process(AIAssistantSessionQueuePayload(session.id), queueMetadata = null)

            waitForIdle(session.id)
            assertEquals(
                listOf(
                    "1 USER_MESSAGE Hello",
                    "1 MODEL_REPLY Let me look. c1:test_echo",
                    """1 TOOL_RESULTS c1:{"echo":"one"}""",
                    "1 MODEL_REPLY - c2:test_echo",
                    """1 TOOL_RESULTS c2:{"echo":"two"}""",
                    "1 MODEL_REPLY Done.",
                ),
                sessionService.getSteps(session.id).map { it.summary() }
            )
        }
    }

    /**
     * Runs the two turns of the script, and returns the results of the tools of the second one, by
     * ID of their calls.
     */
    private fun secondTurnResults(project: Project): Map<String, String> {
        writingTool.target = project.id()
        return asFixedAccount(owner(project)) {
            val session = startSession()
            sessionService.sendMessage(session.id, "Hello")
            waitForIdle(session.id)
            sessionService.sendMessage(session.id, "Check")
            val idle = waitForIdle(session.id)
            assertEquals(2, idle.completedTurn)
            val steps = sessionService.getSteps(session.id).filter { it.turn == 2 }
            assertEquals(
                listOf(
                    "USER_MESSAGE",
                    "MODEL_REPLY",
                    "TOOL_RESULTS",
                    "TOOL_RESULTS",
                    "TOOL_RESULTS",
                    "TOOL_RESULTS",
                    "TOOL_RESULTS",
                    "MODEL_REPLY",
                ),
                steps.map { it.kind.name },
                "One step per tool call, as they happen, then the final answer"
            )
            assertEquals("Checked.", steps.last().text)
            steps.flatMap { it.toolResults }.associate { it.toolCallId to it.content }
        }
    }

    private fun error(content: String?): String =
        content?.parseAsJson()?.path("error")?.asString() ?: error("No result")

    @Test
    fun `A tool error is returned to the model as a result`() {
        val results = secondTurnResults(asAdmin { project() })
        assertEquals("This tool always fails.", error(results["c3"]))
    }

    @Test
    fun `A tool unknown to the assistant is answered with an error`() {
        unlistedTool.called = false
        val results = secondTurnResults(asAdmin { project() })
        assertEquals("The tool `test_unlisted` is not available to this assistant.", error(results["c4"]))
        assertFalse(unlistedTool.called, "Not called")
    }

    @Test
    fun `An invalid input is answered with an error`() {
        val results = secondTurnResults(asAdmin { project() })
        val message = error(results["c5"])
        assertTrue(message.startsWith("Invalid input for the tool `test_echo`:"), message)
        assertTrue(message.contains("text"), message)
    }

    @Test
    fun `A tool attempting a write is refused`() {
        val project = asAdmin { project() }
        val results = secondTurnResults(project)
        assertEquals("read-only context may not use ProjectEdit", error(results["c6"]))
        asAdmin {
            assertNotEquals("Written by a tool", structureService.getProject(project.id).description)
        }
    }

    @Test
    fun `A tool result is truncated to the configured size`() {
        val content = secondTurnResults(asAdmin { project() })["c7"] ?: error("No result")
        val suffix = "\n[Truncated: the first 200 of 1011 characters]"
        assertTrue(content.endsWith(suffix), content)
        assertEquals("""{"text":"""" + "x".repeat(191), content.removeSuffix(suffix))
    }
}
