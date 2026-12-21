package net.nemerosa.ontrack.kdsl.acceptance.tests.ai

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.uid
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantSessionState
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.AIAssistantSessionStepKind
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.DashboardContextUserScope
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionState
import net.nemerosa.ontrack.kdsl.spec.admin.admin
import net.nemerosa.ontrack.kdsl.spec.dashboards.CONFIGURABLE_WIDGET_KEY
import net.nemerosa.ontrack.kdsl.spec.dashboards.configurableWidget
import net.nemerosa.ontrack.kdsl.spec.dashboards.deleteDashboard
import net.nemerosa.ontrack.kdsl.spec.dashboards.findDashboard
import net.nemerosa.ontrack.kdsl.spec.dashboards.findWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.publishWidgetDefinition
import net.nemerosa.ontrack.kdsl.spec.dashboards.saveDashboard
import net.nemerosa.ontrack.kdsl.spec.dashboards.saveWidgetDefinitionDraft
import net.nemerosa.ontrack.kdsl.spec.extension.ai.aiAssistant
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The widget designer assistant through the API, on the `mock` provider (#2255): from a first
 * message to a dashboard, what it cannot do, and what it sees.
 */
class ACCDSLAIAssistantDesigner : AbstractACCDSLAIAssistantTestSupport() {

    @Test
    fun `From a first message to a published definition placed on a dashboard`() {
        val user = assistantUser()
        val draft = user.draft()

        val session = user.designerSession(draft)
        assertEquals(WIDGET_DESIGNER, session.assistant)
        assertEquals("mock-small", session.model, "The default model")
        assertEquals(AIAssistantSessionState.IDLE, session.state)
        assertEquals(emptyList(), session.steps)
        assertEquals(session.id, user.designerSession(draft).id, "One session per draft")

        val title = uid("Assisted ")
        val done = session.sendAndWait("[mock:designer] $title")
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
            done.steps.map { it.kind },
            done.summary()
        )
        // The tools are the real ones: the catalogue of the blocks...
        assertTrue("\"Stat\"" in done.result("c1"), "The blocks are listed: ${done.result("c1")}")
        assertTrue(
            done.result("c1b").parseAsJson().path("blocks").path(0).path("options").has("properties"),
            "The options of Stat are described: ${done.result("c1b")}"
        )
        // ... an invalid proposal, sent back with its problems...
        val invalid = done.result("c2").parseAsJson()
        assertFalse(invalid.path("valid").asBoolean(), "Invalid: $invalid")
        assertTrue(invalid.path("problems").size() > 0, "With problems: $invalid")
        // ... and a valid one
        val valid = done.result("c3").parseAsJson()
        assertTrue(valid.path("valid").asBoolean(), "Valid: $valid")
        assertFalse(valid.has("query"), "The proposal is not repeated in the result: $valid")
        assertEquals("Here is a widget showing the number of projects.", done.steps.last().text)
        assertEquals(4000, done.inputTokens)
        assertEquals(800, done.outputTokens)

        // The assistant never saves anything
        assertEquals(draft.content, user.findWidgetDefinition(draft.id)?.content, "The draft is untouched")

        // Accepting the proposal: the user saves it into the draft, keeping their name
        val proposal = assertNotNull(done.call("c3").arguments)
        val accepted = draft.content.copy(
            query = proposal.path("query").asString(),
            view = proposal.path("view"),
        )
        user.saveWidgetDefinitionDraft(draft.id, accepted)
        val published = user.publishWidgetDefinition(draft.id)
        assertEquals(WidgetDefinitionState.PUBLISHED, published.state)
        assertEquals(draft.name, published.name)
        assertEquals(title, published.content.view?.path("blocks")?.path(0)?.path("options")?.path("title")?.asString())

        // ... and places it on a dashboard
        val uuid = UUID.randomUUID().toString()
        user.saveDashboard(
            uuid = uuid,
            name = uid("dash_"),
            userScope = DashboardContextUserScope.PRIVATE,
            widgets = listOf(configurableWidget(uuid = UUID.randomUUID().toString(), definition = published.id)),
        )
        cleanups += { user.deleteDashboard(uuid) }
        val widget = assertNotNull(user.findDashboard(uuid)).widgets.single()
        assertEquals(CONFIGURABLE_WIDGET_KEY, widget.key)
        assertEquals(published.id, widget.config.path("definition").asString())

        // Publishing the draft closed its session
        assertNull(user.aiAssistant.findSession(session.id), "The session of the draft is gone")
        assertEquals("CLOSED", sessionEndEvent(session.id).values["END"])
    }

    @Test
    fun `The assistant cannot write - a mutation is refused and there is no tool to save`() {
        // A user who may create projects, outside the assistant
        val (_, user) = user(AI_ASSISTANT_USER, GLOBAL_CREATOR)
        val draft = user.draft()
        val projectName = uid("p")

        val done = user.designerSession(draft).sendAndWait("[mock:no-write] $projectName")

        // A mutation is refused by the tool, before anything runs...
        assertTrue(done.result("c1").parseAsJson().has("error"), "Refused: ${done.result("c1")}")
        // ... even next to a query in the same document
        assertTrue(done.result("c2").parseAsJson().has("error"), "Refused: ${done.result("c2")}")
        // ... and there is no tool which saves the definition
        val save = done.result("c3")
        assertTrue(save.parseAsJson().has("error"), "No such tool: $save")
        assertTrue("widget_save_definition" in save, "The unknown tool is named: $save")
        // The turn goes on: a tool call never fails it
        assertEquals("I cannot change anything.", done.steps.last().text)
        assertEquals(AIAssistantSessionStepKind.MODEL_REPLY, done.steps.last().kind)

        assertNull(ontrack.findProjectByName(projectName), "No project was created")
        assertEquals(draft.content, user.findWidgetDefinition(draft.id)?.content, "The draft is untouched")

        // ... whereas the user may create it
        user.createProject(projectName)
        assertNotNull(ontrack.findProjectByName(projectName)).delete()
    }

    @Test
    fun `A user sees through the assistant only what they may see`() {
        withNotGrantProjectViewToAll {
            project {
                val (allowedAccount, allowed) = user()
                ontrack.admin.grantProjectRoleToAccount(this, allowedAccount, PROJECT_READ_ONLY)
                val other = assistantUser()

                // Same script, same message
                val message = "[mock:visibility] $name"
                val seen = allowed.designerSession().sendAndWait(message)
                val notSeen = other.designerSession().sendAndWait(message)

                assertEquals(
                    mapOf("projects" to listOf(mapOf("name" to name))).asJson(),
                    seen.result("c1").parseAsJson().path("data"),
                    "The project is seen by a user allowed to see it"
                )
                val unseen = notSeen.result("c1").parseAsJson().path("data").path("projects")
                assertTrue(unseen.isNull || unseen.isEmpty, "The project is not seen by another user: $unseen")
                listOf(seen, notSeen).forEach {
                    assertEquals("Here is what I found.", it.steps.last().text)
                }
            }
        }
    }

    companion object {
        /** `Roles.PROJECT_READ_ONLY` */
        private const val PROJECT_READ_ONLY = "READ_ONLY"
    }
}
