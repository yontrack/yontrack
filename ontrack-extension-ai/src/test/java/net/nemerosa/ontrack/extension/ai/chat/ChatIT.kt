package net.nemerosa.ontrack.extension.ai.chat

import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.extension.ai.session.AIAssistantDefinitionRegistry
import net.nemerosa.ontrack.extension.ai.session.AIAssistantGuardrails
import net.nemerosa.ontrack.extension.ai.session.AIAssistantMessageContextException
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSession
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionContext
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionNotFoundException
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionService
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionState
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionStepKind
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionTitle
import net.nemerosa.ontrack.extension.ai.session.TestAIAssistantDefinition
import net.nemerosa.ontrack.extension.ai.session.TestRecordingAIProvider
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.AgentTestSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.ReadOnlyTokenException
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.TokenOptions
import net.nemerosa.ontrack.model.structure.TokensService
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.access.AccessDeniedException
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * The chat (#2309), on the `mock` provider: every turn of a session gets the next scripted reply,
 * so that a session has up to four turns.
 *
 * The turns are processed synchronously, as in `AIAssistantSessionIT`. Not transactional.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-chat",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=[" +
                """{"text": "| Validation | Status |\\n|---|---|\\n| unit | PASSED |"}, """ +
                """{"text": "Second."}, """ +
                """{"text": "Third."}, """ +
                """{"text": "Fourth."}""" +
                "]",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ChatIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var definitionRegistry: AIAssistantDefinitionRegistry

    @Autowired
    private lateinit var recorder: TestRecordingAIProvider

    @Autowired
    private lateinit var tokensService: TokensService

    @Autowired
    private lateinit var agentTestSupport: AgentTestSupport

    private fun chatUser(): Account = asAdmin { doCreateAccountWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER) }

    /**
     * Lets the account see the project of the entity.
     */
    private fun Account.withView(entity: ProjectEntity): Account = also {
        asAdmin {
            accountService.saveProjectPermission(
                entity.project.id,
                PermissionTargetType.ACCOUNT,
                id(),
                PermissionInput(Roles.PROJECT_READ_ONLY),
            )
        }
    }

    private fun startChat(): AIAssistantSession = sessionService.startSession(ChatAIAssistantDefinition.ID)

    private fun waitForIdle(sessionId: String): AIAssistantSession {
        var session: AIAssistantSession? = null
        waitUntil("Session $sessionId idle", interval = 200.milliseconds, timeout = 60.seconds) {
            session = sessionService.findSession(sessionId)
            session?.state == AIAssistantSessionState.IDLE
        }
        return session!!
    }

    private fun sendAndWait(sessionId: String, text: String, context: AIAssistantSessionContext? = null) {
        sessionService.sendMessage(sessionId, text, context)
        waitForIdle(sessionId)
    }

    /**
     * System prompt of the last call to the model.
     */
    private fun lastSystemPrompt(): String = recorder.conversations.last().systemPrompt

    @Test
    fun `The chat is a registered assistant, with the scope preamble and the read tools of the MCP server`() {
        val definition = definitionRegistry.getDefinition(ChatAIAssistantDefinition.ID)
        assertEquals(
            "answering questions about the data in this Yontrack instance (projects, branches, builds, promotions, " +
                    "validations, deployments, changes), answering questions about how to use and configure " +
                    "Yontrack from its documentation, and, when allowed, making changes to it through your tools",
            definition.scope
        )
        assertTrue(
            AIAssistantGuardrails.systemPrompt(definition, null).startsWith(AIAssistantGuardrails.preamble(definition.scope))
        )
        assertEquals(
            listOf(
                "list_projects",
                "list_branches",
                "list_builds",
                "find_build",
                "get_build_duration",
                "list_validation_stamps",
                "get_validation_runs",
                "list_promotion_levels",
                "get_promotion_runs",
                "get_build_links",
                "search",
                "search_commits",
                "search_issues",
                "build_readiness",
                "changes_since_deployed",
                "deployments",
                "dependency_builds_at_level",
                "graphql_query",
                "graphql_search_schema",
                "graphql_describe_type",
                "search_docs",
                "read_doc",
                "widget_list_blocks",
                "render_chart",
            ),
            definition.tools
        )
        assertFalse(definition.oneSessionPerContext, "A conversation is not tied to a page")
        // No write tool, nothing with no meaning in the UI
        listOf("agent_policy", "get_pending_action", "get_promotion_level_image", "create_project", "promote_build").forEach {
            assertFalse(it in definition.tools, it)
        }
    }

    @Test
    fun `The tools are declared to the model, and the system prompt starts with the preamble`() {
        asFixedAccount(chatUser()) {
            val session = startChat()
            recorder.conversations.clear()
            sendAndWait(session.id, "Hello")
            val conversation = recorder.conversations.single()
            assertTrue(conversation.systemPrompt.startsWith(AIAssistantGuardrails.preamble(ChatAIAssistantDefinition.SCOPE)))
            assertEquals(
                definitionRegistry.getDefinition(ChatAIAssistantDefinition.ID).tools,
                conversation.tools.map { it.name },
            )
        }
    }

    @Test
    fun `The context of a message is told to the model for its turn only`() {
        val build = asAdmin {
            project<Build> {
                branch<Build>("main") {
                    build("1.0.0")
                }
            }
        }
        asFixedAccount(chatUser().withView(build)) {
            val session = startChat()
            recorder.conversations.clear()
            val context = AIAssistantSessionContext(ChatAIAssistantDefinition.BUILD, build.id.toString())
            sendAndWait(session.id, "Is this build ready?", context)
            val prompt = lastSystemPrompt()
            assertTrue("The user is on the page of the build `1.0.0`" in prompt, prompt)
            assertTrue("of the branch `main` of the project `${build.project.name}`" in prompt, prompt)
            assertTrue("(/build/${build.id})" in prompt, prompt)
            // Next message without the context: it is dropped
            sendAndWait(session.id, "And in general?")
            val next = lastSystemPrompt()
            assertFalse("The user is on the page" in next, next)
            // The context is kept with the message
            val steps = sessionService.getSteps(session.id).filter { it.kind == AIAssistantSessionStepKind.USER_MESSAGE }
            assertEquals(listOf(context, null), steps.map { it.context })
        }
    }

    @Test
    fun `Every kind of page gives a context`() {
        val project = asAdmin { project() }
        val branch = asAdmin { project.branch("main") }
        val pl = asAdmin { branch.promotionLevel("GOLD") }
        val vs = asAdmin { branch.validationStamp("unit") }
        asFixedAccount(chatUser().withView(project)) {
            val session = startChat()
            listOf(
                Triple(ChatAIAssistantDefinition.PROJECT, project.id(), "the project `${project.name}` (/project/${project.id})"),
                Triple(ChatAIAssistantDefinition.BRANCH, branch.id(), "the branch `main` of the project `${project.name}` (/branch/${branch.id})"),
                Triple(ChatAIAssistantDefinition.PROMOTION_LEVEL, pl.id(), "the promotion level `GOLD` of the branch `main` of the project `${project.name}` (/promotionLevel/${pl.id})"),
                Triple(ChatAIAssistantDefinition.VALIDATION_STAMP, vs.id(), "the validation stamp `unit` of the branch `main` of the project `${project.name}` (/validationStamp/${vs.id})"),
            ).forEachIndexed { index, (type, id, expected) ->
                recorder.conversations.clear()
                sendAndWait(session.id, "Message $index", AIAssistantSessionContext(type, id.toString()))
                val prompt = lastSystemPrompt()
                assertTrue(expected in prompt, "$type: $prompt")
            }
        }
    }

    @Test
    fun `The context of a page the user cannot see tells nothing about it`() {
        val build = asAdmin {
            project<Build> {
                branch<Build>("main") {
                    build("secret-build")
                }
            }
        }
        withNoGrantViewToAll {
            asFixedAccount(chatUser()) {
                val session = startChat()
                recorder.conversations.clear()
                sendAndWait(session.id, "What about this?", AIAssistantSessionContext(ChatAIAssistantDefinition.BUILD, build.id.toString()))
                val prompt = lastSystemPrompt()
                assertFalse("secret-build" in prompt, prompt)
                assertTrue("does not exist, or the user cannot see it" in prompt, prompt)
            }
        }
    }

    @Test
    fun `The context of a message is checked`() {
        asFixedAccount(chatUser()) {
            val session = startChat()
            assertThrows<ChatContextException> {
                sessionService.sendMessage(session.id, "Hi", AIAssistantSessionContext("widget-definition-draft", "1"))
            }
            assertThrows<ChatContextException> {
                sessionService.sendMessage(session.id, "Hi", AIAssistantSessionContext(ChatAIAssistantDefinition.BUILD, "not-a-number"))
            }
            // Nothing stored
            assertEquals(0, sessionService.findSession(session.id)?.lastTurn)
            // An assistant which takes no context with a message
            val test = sessionService.startSession(TestAIAssistantDefinition.ID)
            assertThrows<AIAssistantMessageContextException> {
                sessionService.sendMessage(test.id, "Hi", AIAssistantSessionContext(ChatAIAssistantDefinition.BUILD, "1"))
            }
        }
    }

    @Test
    fun `A chat session is about no context`() {
        asFixedAccount(chatUser()) {
            assertThrows<ChatContextException> {
                sessionService.startSession(ChatAIAssistantDefinition.ID, context = AIAssistantSessionContext(ChatAIAssistantDefinition.BUILD, "1"))
            }
        }
    }

    @Test
    fun `GraphQL - the conversations of the current user only, with their titles, and their deletion`() {
        val owner = chatUser()
        val other = chatUser()
        val otherSessionId = asFixedAccount(other) {
            startChat().id.also { sendAndWait(it, "Somebody else's question") }
        }
        asFixedAccount(owner) {
            val first = startChat()
            sendAndWait(first.id, "Is   the build 6.1.0-beta.42 ready for RELEASE? " + "x".repeat(100))
            sendAndWait(first.id, "And now?")
            val second = startChat()
            // Not a chat session
            sessionService.startSession(TestAIAssistantDefinition.ID)

            val sessions = run(
                """
                    {
                        aiAssistantSessions(assistant: "chat") {
                            id
                            assistant
                            title
                        }
                    }
                """
            ).path("aiAssistantSessions")
            assertEquals(listOf(second.id, first.id), sessions.values().map { it.path("id").asString() })
            assertTrue(sessions.values().all { it.path("assistant").asString() == "chat" })
            assertTrue(sessions[0].path("title").isNull, "No message, no title")
            val title = sessions[1].path("title").asString()
            assertTrue(title.startsWith("Is the build 6.1.0-beta.42 ready for RELEASE? xxx"), title)
            assertEquals(AIAssistantSessionTitle.MAX_LENGTH + 1, title.length, title)
            assertTrue(title.endsWith("…"), title)

            // Somebody else's session can be neither read nor deleted
            assertNull(sessionService.findSession(otherSessionId))
            run(
                """
                    mutation {
                        deleteAIAssistantSession(input: {id: "$otherSessionId"}) {
                            errors { message }
                        }
                    }
                """
            ).path("deleteAIAssistantSession").let { payload ->
                assertEquals("No assistant session found with ID $otherSessionId.", payload.path("errors").path(0).path("message").asString())
            }

            // Own session deleted
            run(
                """
                    mutation {
                        deleteAIAssistantSession(input: {id: "${first.id}"}) {
                            errors { message }
                        }
                    }
                """
            ).path("deleteAIAssistantSession").let { payload ->
                assertTrue(payload.path("errors").isNull || payload.path("errors").isEmpty, "No error")
            }
            assertThrows<AIAssistantSessionNotFoundException> { sessionService.getSteps(first.id) }
            assertEquals(
                listOf(second.id),
                sessionService.findSessions(assistant = ChatAIAssistantDefinition.ID).map { it.id }
            )
        }
        // Still there for its owner
        asFixedAccount(other) {
            assertEquals(otherSessionId, sessionService.findSession(otherSessionId)?.id)
        }
    }

    @Test
    fun `GraphQL - a message with a context, the context kept with the step`() {
        val project = asAdmin { project() }
        asFixedAccount(chatUser().withView(project)) {
            val session = startChat()
            run(
                """
                    mutation {
                        sendAIAssistantMessage(input: {
                            sessionId: "${session.id}",
                            text: "Tell me about this project",
                            context: {type: "PROJECT", id: "${project.id}"}
                        }) {
                            errors { message }
                        }
                    }
                """
            ).path("sendAIAssistantMessage").let { payload ->
                assertTrue(payload.path("errors").isNull || payload.path("errors").isEmpty, "No error")
            }
            waitForIdle(session.id)
            val steps = run(
                """
                    {
                        aiAssistantSession(id: "${session.id}") {
                            steps { kind text context { type id } }
                        }
                    }
                """
            ).path("aiAssistantSession").path("steps")
            val message = steps.values().first { it.path("kind").asString() == "USER_MESSAGE" }
            assertEquals("PROJECT", message.path("context").path("type").asString())
            assertEquals(project.id.toString(), message.path("context").path("id").asString())
            val reply = steps.values().first { it.path("kind").asString() == "MODEL_REPLY" }
            assertTrue(reply.path("context").isNull)
            assertEquals("| Validation | Status |\n|---|---|\n| unit | PASSED |", reply.path("text").asString())
        }
    }

    @Test
    fun `Refused without AssistantUse`() {
        asAccountWithGlobalRole(Roles.GLOBAL_PARTICIPANT) {
            assertThrows<AccessDeniedException> { startChat() }
            assertThrows<AccessDeniedException> { sessionService.findSessions(assistant = ChatAIAssistantDefinition.ID) }
        }
    }

    @Test
    fun `Refused to a read-only token`() {
        val owner = chatUser()
        val token = asAdmin {
            tokensService.generateToken(owner.id(), TokenOptions(name = "ro", readOnly = true)).value
        }
        agentTestSupport.withToken(token) {
            assertThrows<ReadOnlyTokenException> { startChat() }
            assertThrows<ReadOnlyTokenException> { sessionService.findSessions(assistant = ChatAIAssistantDefinition.ID) }
        }
    }
}
