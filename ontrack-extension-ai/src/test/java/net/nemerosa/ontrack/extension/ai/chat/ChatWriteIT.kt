package net.nemerosa.ontrack.extension.ai.chat

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.agent.AgentAction
import net.nemerosa.ontrack.extension.ai.agent.AgentActionRepository
import net.nemerosa.ontrack.extension.ai.agent.AgentActionService
import net.nemerosa.ontrack.extension.ai.agent.AgentActionServiceImpl
import net.nemerosa.ontrack.extension.ai.agent.AgentActionStatus
import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteMode
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeRepository
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeService
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeSettings
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.extension.ai.session.AIAssistantDefinition
import net.nemerosa.ontrack.extension.ai.session.AIAssistantGuardrails
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSession
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionEngine
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionService
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionState
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionStep
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionStepKind
import net.nemerosa.ontrack.extension.ai.session.TestRecordingAIProvider
import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIWriteToolRegistry
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * Lowers the write mode of the chat of the current user to read-only, as if the user did it while the
 * turn runs (#2311): through the repository, the tool running narrowed to read-only.
 */
@Component
class TestLowerChatModeAITool(
    private val securityService: SecurityService,
    private val repository: AgentWriteModeRepository,
) : AITool {
    override val name = "test_lower_chat_mode"
    override val description = "Lowers the write mode of the chat of the user"
    override val inputSchema: JsonNode = """{"type": "object"}""".parseAsJson()
    override fun execute(input: JsonNode): JsonNode {
        val account = securityService.currentUser?.account ?: error("No account")
        repository.saveMode(account.id(), AgentChannel.CHAT, AgentWriteMode.READ_ONLY)
        return mapOf("lowered" to true).asJson()
    }
}

/**
 * An assistant of the tests writing through the chat channel, with [TestLowerChatModeAITool].
 */
@Component
class TestWriterAIAssistantDefinition : AIAssistantDefinition {
    override val id = ID
    override val name = "Test writer"
    override val scope = "testing the writes of the assistants"
    override val systemPrompt = "You write."
    override val tools = listOf("test_lower_chat_mode")
    override val writeChannel = AgentChannel.CHAT
    override val writeTools = listOf("create_build")

    companion object {
        const val ID = "test-writer"
    }
}

/**
 * The writes of the chat (#2311), on the `mock` provider. The first message of a conversation names
 * its script and the project its build is created in: `[mock:write] <project>`, whose first reply
 * asks for the build `1.0` on `main`.
 *
 * The turns are processed synchronously - the follow-up turn of a decision too, within the decision.
 * Not transactional: a tool runs on a thread of its own, and must find what the test created.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-chat",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script={" +
                """"write": [""" +
                """{"text": "Creating it.", "toolCalls": [{"id": "w1", "name": "create_build", "arguments": {"project": "{{input}}", "branch": "main", "name": "1.0"}}]}, """ +
                """{"text": "Noted."}, """ +
                """{"text": "Third."}""" +
                "], " +
                """"lower": [""" +
                """{"toolCalls": [{"id": "l1", "name": "test_lower_chat_mode", "arguments": {}}, {"id": "l2", "name": "create_build", "arguments": {"project": "{{input}}", "branch": "main", "name": "1.0"}}]}, """ +
                """{"text": "Refused."}""" +
                "]" +
                "}",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ChatWriteIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var recorder: TestRecordingAIProvider

    @Autowired
    private lateinit var agentWriteModeService: AgentWriteModeService

    @Autowired
    private lateinit var agentActionService: AgentActionService

    @Autowired
    private lateinit var agentActionServiceImpl: AgentActionServiceImpl

    @Autowired
    private lateinit var agentActionRepository: AgentActionRepository

    @Autowired
    private lateinit var writeToolRegistry: AIWriteToolRegistry

    private fun newBranch(): Branch {
        lateinit var branch: Branch
        asAdmin { project { branch = branch("main") } }
        return branch
    }

    /**
     * A user of the chat, owner of the project of the branch, in a write mode of the chat
     */
    private fun writer(branch: Branch, mode: AgentWriteMode?): Account {
        val account = asAdmin { doCreateAccountWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER) }
        asAdmin {
            accountService.saveProjectPermission(
                branch.project.id,
                PermissionTargetType.ACCOUNT,
                account.id(),
                PermissionInput(Roles.PROJECT_OWNER),
            )
        }
        if (mode != null) {
            asFixedAccount(account).call { agentWriteModeService.setWriteMode(AgentChannel.CHAT, mode) }
        }
        return account
    }

    private fun withCeilings(chat: AgentWriteMode, mcp: AgentWriteMode = AgentWriteMode.READ_ONLY, code: () -> Unit) {
        withSettings<AgentWriteModeSettings> {
            asAdmin { settingsManagerService.saveSettings(AgentWriteModeSettings(mcp = mcp, chat = chat)) }
            code()
        }
    }

    private fun waitForIdle(sessionId: String): AIAssistantSession {
        var session: AIAssistantSession? = null
        waitUntil("Session $sessionId idle", interval = 200.milliseconds, timeout = 60.seconds) {
            session = sessionService.findSession(sessionId)
            session?.state == AIAssistantSessionState.IDLE
        }
        return session!!
    }

    /**
     * Starts a conversation of the chat - or of another assistant - asking for the build, and waits
     * for its first turn
     */
    private fun ask(branch: Branch, script: String = "write", assistant: String = ChatAIAssistantDefinition.ID): AIAssistantSession {
        val session = sessionService.startSession(assistant)
        recorder.conversations.clear()
        sessionService.sendMessage(session.id, "[mock:$script] ${branch.project.name}")
        return waitForIdle(session.id)
    }

    private fun steps(sessionId: String): List<AIAssistantSessionStep> = sessionService.getSteps(sessionId)

    private fun kinds(sessionId: String): List<AIAssistantSessionStepKind> = steps(sessionId).map { it.kind }

    private fun findBuild(branch: Branch): Build? =
        asAdmin { structureService.findBuildByName(branch.project.name, branch.name, "1.0").orElse(null) }

    private fun action(id: String): AgentAction = assertNotNull(agentActionRepository.findById(id))

    private fun pendingActionId(sessionId: String): String =
        assertNotNull(steps(sessionId).single { it.kind == AIAssistantSessionStepKind.PENDING_ACTION }.actionId)

    @Test
    fun `A read-only user gets no write tool, and a write is refused`() {
        val branch = newBranch()
        withCeilings(chat = AgentWriteMode.AUTO) {
            asFixedAccount(writer(branch, mode = null)).call {
                val session = ask(branch)
                val conversation = recorder.conversations.first()
                val names = conversation.tools.map { it.name }
                assertFalse("create_build" in names, "No write tool: $names")
                assertTrue(conversation.systemPrompt.startsWith(AIAssistantGuardrails.preamble(ChatAIAssistantDefinition.SCOPE, writes = false)))
                // The call of the script is refused, and the turn goes on
                assertEquals(
                    listOf(
                        AIAssistantSessionStepKind.USER_MESSAGE,
                        AIAssistantSessionStepKind.MODEL_REPLY,
                        AIAssistantSessionStepKind.TOOL_RESULTS,
                        AIAssistantSessionStepKind.MODEL_REPLY,
                    ),
                    kinds(session.id),
                )
                val result = steps(session.id)[2]
                assertNull(result.actionId, "Nothing recorded")
                assertTrue("Writes are not enabled" in result.toolResults.single().content, result.toolResults.single().content)
                assertNull(findBuild(branch))
            }
        }
    }

    @Test
    fun `In confirm, a write records a pending action and ends the turn, approval runs it and starts a follow-up turn`() {
        val branch = newBranch()
        withCeilings(chat = AgentWriteMode.CONFIRM) {
            asFixedAccount(writer(branch, AgentWriteMode.CONFIRM)).call {
                val session = ask(branch)
                val conversation = recorder.conversations.first()
                val names = conversation.tools.map { it.name }
                assertEquals(ChatAIAssistantDefinition.TOOLS + ChatAIAssistantDefinition.WRITE_TOOLS, names)
                assertTrue(conversation.systemPrompt.startsWith(AIAssistantGuardrails.preamble(ChatAIAssistantDefinition.SCOPE, writes = true)))

                assertEquals(
                    listOf(
                        AIAssistantSessionStepKind.USER_MESSAGE,
                        AIAssistantSessionStepKind.MODEL_REPLY,
                        AIAssistantSessionStepKind.TOOL_RESULTS,
                        AIAssistantSessionStepKind.PENDING_ACTION,
                    ),
                    kinds(session.id),
                )
                assertEquals(1, recorder.conversations.size, "The model is not called again")
                val content = steps(session.id)[2].toolResults.single().content.parseAsJson()
                assertEquals("pending", content.path("status").asString())
                assertEquals(AIAssistantSessionEngine.PENDING_INSTRUCTIONS, content.path("instructions").asString())
                val id = pendingActionId(session.id)
                assertEquals(id, content.path("id").asString())
                assertNull(findBuild(branch), "Nothing created yet")
                val action = action(id)
                assertEquals(AgentActionStatus.PENDING, action.status)
                assertEquals(AgentChannel.CHAT, action.channel)
                assertEquals(session.id, action.agentSession)
                assertTrue(action.agentSessionLink!!.endsWith("/ai/chat/${session.id}"), action.agentSessionLink)
                assertTrue(agentActionService.getPendingActions().any { it.action.id == id }, "On the page of the agent actions")

                // Approval through GraphQL, as on the card
                recorder.conversations.clear()
                val payload = run(
                    """mutation { approveAgentAction(input: {id: "$id"}) { errors { message } action { status } } }"""
                ).path("approveAgentAction")
                assertEquals("EXECUTED", payload.path("action").path("status").asString(), payload.toString())
                assertNotNull(findBuild(branch), "Yontrack ran the stored call")

                waitForIdle(session.id)
                val after = steps(session.id)
                assertEquals(
                    listOf(AIAssistantSessionStepKind.ACTION_OUTCOME, AIAssistantSessionStepKind.MODEL_REPLY),
                    after.filter { it.turn == 2 }.map { it.kind },
                )
                val outcome = after.single { it.kind == AIAssistantSessionStepKind.ACTION_OUTCOME }
                assertEquals(id, outcome.actionId)
                assertTrue("approved" in outcome.text!!, outcome.text)
                assertEquals("Noted.", after.last().text)
                // The model is told of the outcome
                val told = recorder.conversations.single().messages.filterIsInstance<AIUserMessage>().last().text
                assertTrue("Yontrack made it" in told, told)

                // The step gives the action through GraphQL
                val gql = run(
                    """{ aiAssistantSession(id: "${session.id}") { steps { kind actionId agentAction { id status channel tool } } } }"""
                ).path("aiAssistantSession").path("steps").values().first { it.path("kind").asString() == "PENDING_ACTION" }
                assertEquals(id, gql.path("actionId").asString())
                assertEquals("EXECUTED", gql.path("agentAction").path("status").asString())
                assertEquals("CHAT", gql.path("agentAction").path("channel").asString())
                assertEquals("create_build", gql.path("agentAction").path("tool").asString())
            }
        }
    }

    @Test
    fun `In confirm, a declined write changes nothing and starts a follow-up turn`() {
        val branch = newBranch()
        withCeilings(chat = AgentWriteMode.CONFIRM) {
            asFixedAccount(writer(branch, AgentWriteMode.CONFIRM)).call {
                val session = ask(branch)
                val id = pendingActionId(session.id)
                agentActionService.reject(id)
                waitForIdle(session.id)
                assertNull(findBuild(branch))
                assertEquals(AgentActionStatus.REJECTED, action(id).status)
                val after = steps(session.id).filter { it.turn == 2 }
                assertEquals(
                    listOf(AIAssistantSessionStepKind.ACTION_OUTCOME, AIAssistantSessionStepKind.MODEL_REPLY),
                    after.map { it.kind },
                )
                assertTrue("declined" in after.first().text!!, after.first().text)
            }
        }
    }

    @Test
    fun `In confirm, an action which expires starts no turn`() {
        val branch = newBranch()
        withCeilings(chat = AgentWriteMode.CONFIRM) {
            asFixedAccount(writer(branch, AgentWriteMode.CONFIRM)).call {
                val session = ask(branch)
                val id = pendingActionId(session.id)
                agentActionServiceImpl.expire(Time.now().plusDays(1))
                assertEquals(AgentActionStatus.EXPIRED, action(id).status)
                val after = assertNotNull(sessionService.findSession(session.id))
                assertEquals(1, after.lastTurn, "No follow-up turn")
                assertEquals(AIAssistantSessionState.IDLE, after.state)
                assertNull(findBuild(branch))
            }
        }
    }

    @Test
    fun `The user may keep chatting while an action is pending, and approve it later`() {
        val branch = newBranch()
        withCeilings(chat = AgentWriteMode.CONFIRM) {
            asFixedAccount(writer(branch, AgentWriteMode.CONFIRM)).call {
                val session = ask(branch)
                val id = pendingActionId(session.id)
                sessionService.sendMessage(session.id, "Meanwhile?")
                waitForIdle(session.id)
                assertEquals(AgentActionStatus.PENDING, action(id).status, "Still pending")
                agentActionService.approve(id)
                waitForIdle(session.id)
                assertNotNull(findBuild(branch))
                assertEquals(
                    listOf(AIAssistantSessionStepKind.ACTION_OUTCOME, AIAssistantSessionStepKind.MODEL_REPLY),
                    steps(session.id).filter { it.turn == 3 }.map { it.kind },
                )
            }
        }
    }

    @Test
    fun `In auto, a write runs at once and the turn goes on`() {
        val branch = newBranch()
        withCeilings(chat = AgentWriteMode.AUTO) {
            asFixedAccount(writer(branch, AgentWriteMode.AUTO)).call {
                val session = ask(branch)
                assertEquals(
                    listOf(
                        AIAssistantSessionStepKind.USER_MESSAGE,
                        AIAssistantSessionStepKind.MODEL_REPLY,
                        AIAssistantSessionStepKind.TOOL_RESULTS,
                        AIAssistantSessionStepKind.MODEL_REPLY,
                    ),
                    kinds(session.id),
                )
                val result = steps(session.id)[2]
                val id = assertNotNull(result.actionId, "The action of the card")
                assertEquals(AgentActionStatus.EXECUTED, action(id).status)
                assertEquals(session.id, action(id).agentSession)
                assertNotNull(findBuild(branch), "Run as the user, not narrowed to read-only")
                assertEquals("Noted.", steps(session.id).last().text)
            }
        }
    }

    @Test
    fun `A mode lowered between the start of the turn and the call refuses the write`() {
        val branch = newBranch()
        withCeilings(chat = AgentWriteMode.AUTO) {
            asFixedAccount(writer(branch, AgentWriteMode.AUTO)).call {
                val session = ask(branch, script = "lower", assistant = TestWriterAIAssistantDefinition.ID)
                // Offered at the start of the turn
                assertTrue("create_build" in recorder.conversations.first().tools.map { it.name })
                val write = steps(session.id).filter { it.kind == AIAssistantSessionStepKind.TOOL_RESULTS }
                    .flatMap { it.toolResults }
                    .single { it.name == "create_build" }
                assertTrue("Writes are not enabled" in write.content, write.content)
                assertNull(findBuild(branch))
                assertEquals(AgentWriteMode.READ_ONLY, agentWriteModeService.getEffectiveMode(AgentChannel.CHAT))
                assertEquals("Refused.", steps(session.id).last().text)
            }
        }
    }

    @Test
    fun `The chat mode is independent of the MCP one`() {
        val branch = newBranch()
        withCeilings(chat = AgentWriteMode.CONFIRM, mcp = AgentWriteMode.AUTO) {
            val account = writer(branch, AgentWriteMode.CONFIRM)
            asFixedAccount(account).call {
                agentWriteModeService.setWriteMode(AgentChannel.MCP, AgentWriteMode.AUTO)
                val session = ask(branch)
                // Pending in the chat, whatever the MCP mode
                assertEquals(AgentActionStatus.PENDING, action(pendingActionId(session.id)).status)
                assertNull(findBuild(branch))
            }
        }
    }

    @Test
    fun `The change of the demo conversation is a valid call of a write tool of the chat`() {
        // `scripts/dev-stack.sh` points the mock provider at it
        val demo = Path.of("..", "compose", "ai", "demo-chat-script.json").toAbsolutePath().normalize()
        val calls = Files.readString(demo).parseAsJson()
            .path("default")
            .flatMap { it.path("toolCalls") }
            .filter { it.path("name").asString() in ChatAIAssistantDefinition.WRITE_TOOLS }
        val call = calls.single()
        assertEquals(emptyList(), writeToolRegistry.validateInput(call.path("name").asString(), call.path("arguments")))
    }
}
