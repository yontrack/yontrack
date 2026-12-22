package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.extension.ai.session.AIAssistantDefinitionRegistry
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSession
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionContext
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionService
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionState
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionStep
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionStepKind
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.dashboards.WidgetDefinition
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionService
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * The widget designer, on the `mock` provider.
 *
 * The script, the same for every session - its first turn:
 *
 * 1. the index of the blocks is listed, and the `Stat` block is described;
 * 2. an invalid definition is proposed - a field which does not exist, a block which does not exist;
 * 3. a valid definition is proposed - the number of projects;
 * 4. a final answer.
 *
 * The turns are processed synchronously, as in `AIAssistantSessionIT`. Not transactional.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-widgets",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=[" +
                """{"text": "Let me look at the blocks.", "toolCalls": [{"id": "c1", "name": "widget_list_blocks", "arguments": {}}, {"id": "c1b", "name": "widget_list_blocks", "arguments": {"types": ["Stat"]}}]}, """ +
                """{"toolCalls": [{"id": "c2", "name": "widget_propose_definition", "arguments": {"query": "{ projects { noSuchField } }", "view": {"version": 1, "blocks": [{"type": "NoSuchBlock"}]}}}]}, """ +
                """{"toolCalls": [{"id": "c3", "name": "widget_propose_definition", "arguments": {"query": "{ projects { name } }", "variables": [], "view": {"version": 1, "blocks": [{"type": "Stat", "options": {"title": "Projects", "value": {"${'$'}path": "/projects", "transforms": [{"type": "count"}]}}}]}}}]}, """ +
                """{"text": "Here is a widget showing the number of projects."}""" +
                "]",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WidgetDesignerIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var widgetDefinitionService: WidgetDefinitionService

    @Autowired
    private lateinit var definitionRegistry: AIAssistantDefinitionRegistry

    private fun designerUser(): Account =
        asAdmin { doCreateAccountWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER) }

    private fun content(
        name: String = uid("wd_"),
        query: String = "{ projects { name } }",
    ) = WidgetDefinitionContent(
        name = name,
        description = "A widget",
        query = query,
        variables = emptyList(),
        view = mapOf("version" to 1, "blocks" to emptyList<Any>()).asJson(),
    )

    private fun context(draft: WidgetDefinition) =
        AIAssistantSessionContext(WidgetDesignerAIAssistantDefinition.CONTEXT_TYPE, draft.id)

    private fun startSession(draft: WidgetDefinition): AIAssistantSession =
        sessionService.startSession(WidgetDesignerAIAssistantDefinition.ID, context = context(draft))

    private fun waitForIdle(sessionId: String): AIAssistantSession {
        var session: AIAssistantSession? = null
        waitUntil("Session $sessionId idle", interval = 200.milliseconds, timeout = 120.seconds) {
            session = sessionService.findSession(sessionId)
            session?.state == AIAssistantSessionState.IDLE
        }
        return session!!
    }

    private fun List<AIAssistantSessionStep>.result(toolCallId: String) =
        filter { it.kind == AIAssistantSessionStepKind.TOOL_RESULTS }
            .flatMap { it.toolResults }
            .first { it.toolCallId == toolCallId }
            .content.parseAsJson()

    @Test
    fun `A scripted session ends in a valid proposal, an invalid one having been returned to the model, and nothing is written to the draft`() {
        asFixedAccount(designerUser()) {
            val draft = widgetDefinitionService.createDraft(content())
            val session = startSession(draft)
            sessionService.sendMessage(session.id, "Show the number of projects")
            val idle = waitForIdle(session.id)
            assertEquals(1, idle.completedTurn)
            val steps = sessionService.getSteps(session.id)
            assertEquals(
                listOf(
                    AIAssistantSessionStepKind.USER_MESSAGE,
                    AIAssistantSessionStepKind.MODEL_REPLY,
                    AIAssistantSessionStepKind.TOOL_RESULTS,
                    AIAssistantSessionStepKind.TOOL_RESULTS,
                    AIAssistantSessionStepKind.MODEL_REPLY,
                    AIAssistantSessionStepKind.TOOL_RESULTS,
                    AIAssistantSessionStepKind.MODEL_REPLY,
                    AIAssistantSessionStepKind.TOOL_RESULTS,
                    AIAssistantSessionStepKind.MODEL_REPLY,
                ),
                steps.map { it.kind }
            )
            assertEquals("Here is a widget showing the number of projects.", steps.last().text)

            // The index of the blocks: no options, no definitions
            val index = steps.result("c1")
            assertFalse(index.has("truncated"), "The index fits in a tool result")
            val indexed = index.path("blocks").first { it.path("key").asString() == "Stat" }
            assertTrue(indexed.path("description").asString().isNotBlank())
            assertFalse(indexed.has("options"))
            assertFalse(index.has("definitions"))
            assertTrue(index.path("view").path("properties").has("blocks"))
            // The transforms and the formatters, by their keys (#2286)
            assertTrue(index.path("transforms").any { it.path("key").asString() == "count" })

            // The `Stat` block, with its options and the definitions they need
            val details = steps.result("c1b")
            val stat = details.path("blocks").single()
            assertEquals("Stat", stat.path("key").asString())
            assertTrue(stat.path("options").path("properties").has("value"))
            assertTrue(details.path("definitions").has("binding"))
            // The transforms are asked for apart, never given as a definition (#2286)
            assertFalse(details.path("definitions").has("transform"))
            assertFalse(details.path("definitions").properties().any { it.key.startsWith("block") })

            // The invalid proposal: its problems are returned to the model
            val invalid = steps.result("c2")
            assertFalse(invalid.path("valid").asBoolean())
            val codes: Set<String> = invalid.path("problems").toList().map { node -> node.path("code").asString() }.toSet()
            assertTrue("QUERY_INVALID" in codes, "Unknown field: $codes")
            assertTrue("VIEW_UNKNOWN_BLOCK" in codes, "Unknown block: $codes")
            assertFalse("NAME_REQUIRED" in codes, "The name is not part of a proposal")

            // The valid proposal, stored as the arguments of its call
            val valid = steps.result("c3")
            assertTrue(valid.path("valid").asBoolean(), "Valid: $valid")
            val proposal = steps.filter { it.kind == AIAssistantSessionStepKind.MODEL_REPLY }
                .flatMap { it.toolCalls }
                .first { it.id == "c3" }
                .arguments
            assertEquals("{ projects { name } }", proposal.path("query").asString())

            // Nothing was written to the draft
            assertEquals(draft, widgetDefinitionService.getDefinition(draft.id))
        }
    }

    @Test
    fun `A draft has at most one session, which is resumed when the designer is started again`() {
        asFixedAccount(designerUser()) {
            val draft = widgetDefinitionService.createDraft(content())
            val session = startSession(draft)
            assertEquals(session.id, startSession(draft).id)
            assertEquals(listOf(session.id), sessionService.findSessions(context(draft)).map { it.id })
            // Another draft, another session
            val other = widgetDefinitionService.createDraft(content())
            assertNotEquals(session.id, startSession(other).id)
        }
    }

    @Test
    fun `A session of the designer is about a draft of the user`() {
        val author = designerUser()
        val draft = asFixedAccount(author) { widgetDefinitionService.createDraft(content()) }
        val published = asFixedAccount(author) {
            widgetDefinitionService.publish(widgetDefinitionService.createDraft(content()).id)
        }
        asFixedAccount(author) {
            assertThrows<WidgetDesignerContextException> {
                sessionService.startSession(WidgetDesignerAIAssistantDefinition.ID)
            }
            assertThrows<WidgetDesignerContextException> {
                sessionService.startSession(
                    WidgetDesignerAIAssistantDefinition.ID,
                    context = AIAssistantSessionContext("something-else", draft.id),
                )
            }
            assertThrows<WidgetDesignerContextException> { startSession(published) }
        }
        // The draft of somebody else is not found
        asFixedAccount(designerUser()) {
            assertThrows<WidgetDesignerContextException> { startSession(draft) }
        }
    }

    @Test
    fun `Publishing the draft deletes the conversation`() {
        asFixedAccount(designerUser()) {
            val draft = widgetDefinitionService.createDraft(content())
            val session = startSession(draft)
            sessionService.sendMessage(session.id, "Show the number of projects")
            waitForIdle(session.id)
            widgetDefinitionService.publish(draft.id)
            assertNull(sessionService.findSession(session.id))
            assertEquals(emptyList(), sessionService.findSessions(context(draft)))
        }
    }

    @Test
    fun `Publishing a draft opened on a definition deletes the conversation`() {
        asFixedAccount(designerUser()) {
            val published = widgetDefinitionService.publish(widgetDefinitionService.createDraft(content()).id)
            val draft = widgetDefinitionService.openDraft(published.id)
            val session = startSession(draft)
            widgetDefinitionService.publish(draft.id)
            assertNull(sessionService.findSession(session.id))
        }
    }

    @Test
    fun `Deleting the draft deletes the conversation`() {
        asFixedAccount(designerUser()) {
            val draft = widgetDefinitionService.createDraft(content())
            val session = startSession(draft)
            widgetDefinitionService.delete(draft.id)
            assertNull(sessionService.findSession(session.id))
        }
    }

    @Test
    fun `A draft whose session is gone gets a new one, seeded with the draft as it is`() {
        asFixedAccount(designerUser()) {
            val draft = widgetDefinitionService.createDraft(content())
            val first = startSession(draft)
            // Gone, as after the retention
            sessionService.deleteSession(first.id)
            val second = startSession(draft)
            assertNotEquals(first.id, second.id)
            assertNotNull(sessionService.findSession(second.id))
        }
    }

    @Test
    fun `A session on a draft opened on an existing definition is seeded with it, and follows its edits`() {
        asFixedAccount(designerUser()) {
            val published = widgetDefinitionService.publish(
                widgetDefinitionService.createDraft(content(query = "{ projects { id name } }")).id
            )
            val draft = widgetDefinitionService.openDraft(published.id)
            val session = startSession(draft)
            val definition = definitionRegistry.getDefinition(session.assistant)
            val prompt = asReadOnly { definition.contextPrompt(context(draft)) }
            assertNotNull(prompt)
            assertTrue("{ projects { id name } }" in prompt, prompt)
            assertTrue(published.name in prompt, prompt)
            assertTrue("opened on a published definition" in prompt, prompt)
            // An edit by hand is what the next call sees
            widgetDefinitionService.saveDraft(draft.id, draft.content.copy(query = "{ projects { name } }"))
            val edited = asReadOnly { definition.contextPrompt(context(draft)) }
            assertNotNull(edited)
            assertTrue("{ projects { name } }" in edited, edited)
        }
    }

    private fun <T> asReadOnly(code: () -> T): T = securityService.asReadOnly(code)
}
