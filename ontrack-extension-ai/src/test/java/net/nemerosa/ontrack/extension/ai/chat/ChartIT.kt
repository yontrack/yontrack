package net.nemerosa.ontrack.extension.ai.chat

import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.extension.ai.session.AIAssistantDefinitionRegistry
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSession
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionService
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionState
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionStep
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionStepKind
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Project
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * The charts of the chat (#2310), on the `mock` provider. The script, its first turn - `{{input}}`
 * being the name of a project:
 *
 * 1. three charts: `c1`, a table rather than a chart; `c2`, a mutation; `c3`, a line chart of the
 *    builds of the branch of the project, its name given as the default of a variable;
 * 2. a final answer.
 *
 * The turns are processed synchronously, as in `AIAssistantSessionIT`. Not transactional.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.enabled=true",
        "ontrack.config.extension.ai.provider=mock",
        "ontrack.config.extension.ai.models=mock-chart",
        // One line: a property source is read as a properties file
        "ontrack.config.extension.ai.mock.script=[" +
                """{"toolCalls": [""" +
                """{"id": "c1", "name": "render_chart", "arguments": {"title": "Projects", "query": "{ projects { name } }", "view": {"version": 1, "blocks": [{"type": "Text", "options": {"content": "Projects"}}]}}}, """ +
                """{"id": "c2", "name": "render_chart", "arguments": {"title": "Created", "query": "mutation { createProject(input: {name: \\"x\\"}) { errors { message } } }", "view": {"version": 1, "blocks": [{"type": "ChartBar", "options": {"data": {"${'$'}path": "/projects"}, "category": "/name", "series": [{"field": "/id", "label": "ID"}]}}]}}}, """ +
                """{"id": "c3", "name": "render_chart", "arguments": {"title": "Builds of {{input}}", "query": "query Builds(${'$'}project: String!) { branches(project: ${'$'}project) { buildsPaginated(size: 20) { pageItems { id name } } } }", "variables": [{"name": "project", "label": "Project", "type": "STRING", "required": true, "default": "{{input}}"}], "view": {"version": 1, "blocks": [{"type": "ChartLine", "options": {"data": {"${'$'}path": "/branches/0/buildsPaginated/pageItems"}, "category": "/name", "series": [{"field": "/id", "label": "ID"}]}}]}}}""" +
                """]}, """ +
                """{"text": "Here is the chart."}""" +
                "]",
        "ontrack.extension.queue.specific.ai-assistant-session.async=false",
        "ontrack.extension.queue.general.warn-if-sync=false",
    ]
)
@OptIn(ExperimentalTime::class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ChartIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var sessionService: AIAssistantSessionService

    @Autowired
    private lateinit var definitionRegistry: AIAssistantDefinitionRegistry

    @Autowired
    private lateinit var renderChartAITool: RenderChartAITool

    private fun chatUser(): Account = asAdmin { doCreateAccountWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER) }

    private fun Account.withView(project: Project): Account = also {
        asAdmin {
            accountService.saveProjectPermission(
                project.id,
                PermissionTargetType.ACCOUNT,
                id(),
                PermissionInput(Roles.PROJECT_READ_ONLY),
            )
        }
    }

    private fun projectWithBuilds(): Project = asAdmin {
        project {
            branch("main") {
                build("1.0")
                build("1.1")
                build("1.2")
            }
        }
    }

    private fun chartTurn(projectName: String): List<AIAssistantSessionStep> {
        val session = sessionService.startSession(ChatAIAssistantDefinition.ID)
        sessionService.sendMessage(session.id, projectName)
        var idle: AIAssistantSession? = null
        waitUntil("Session ${session.id} idle", interval = 200.milliseconds, timeout = 60.seconds) {
            idle = sessionService.findSession(session.id)
            idle?.state == AIAssistantSessionState.IDLE
        }
        assertEquals(1, idle!!.completedTurn)
        return sessionService.getSteps(session.id)
    }

    private fun List<AIAssistantSessionStep>.result(toolCallId: String) =
        filter { it.kind == AIAssistantSessionStepKind.TOOL_RESULTS }
            .flatMap { it.toolResults }
            .first { it.toolCallId == toolCallId }
            .content.parseAsJson()

    @Test
    fun `The chat draws charts, and is told to`() {
        val definition = definitionRegistry.getDefinition(ChatAIAssistantDefinition.ID)
        assertTrue(RenderChartAITool.NAME in definition.tools)
        assertTrue("widget_list_blocks" in definition.tools, "The options of the chart blocks")
        assertTrue(
            "Use `render_chart` whenever a trend over time or a distribution across categories" in definition.systemPrompt,
            definition.systemPrompt
        )
    }

    @Test
    fun `A valid chart returns a summary of its data, run as the user, and is stored as the arguments of its call`() {
        val project = projectWithBuilds()
        asFixedAccount(chatUser().withView(project)) {
            val steps = chartTurn(project.name)
            assertEquals("Here is the chart.", steps.last().text)

            val valid = steps.result("c3")
            assertTrue(valid.path("valid").asBoolean(), "Valid: $valid")
            assertEquals(3, valid.path("rows").asInt())
            assertEquals(3, valid.path("sample").size())
            assertTrue(valid.path("sample").all { it.has("name") })

            // The chart is the arguments of its call: the definition, never the data
            val chart = steps.filter { it.kind == AIAssistantSessionStepKind.MODEL_REPLY }
                .flatMap { it.toolCalls }
                .first { it.id == "c3" }
                .arguments
            assertEquals("Builds of ${project.name}", chart.path("title").asString())
            assertEquals("ChartLine", chart.path("view").path("blocks").path(0).path("type").asString())
            assertFalse(chart.toString().contains("1.1"), "No data in the chart")
        }
    }

    @Test
    fun `An invalid chart returns its problems to the model`() {
        val project = projectWithBuilds()
        asFixedAccount(chatUser().withView(project)) {
            val steps = chartTurn(project.name)

            val table = steps.result("c1")
            assertFalse(table.path("valid").asBoolean())
            assertEquals(
                listOf("/view/blocks/0/type"),
                table.path("problems").toList().map { node -> node.path("location").asString() },
            )

            val mutation = steps.result("c2")
            assertFalse(mutation.path("valid").asBoolean())
            val codes: List<String> = mutation.path("problems").toList().map { node -> node.path("code").asString() }
            assertTrue("QUERY_NOT_A_QUERY" in codes, "A mutation is refused: $codes")
        }
    }

    @Test
    fun `A user without access to the project gets no data from it`() {
        val project = projectWithBuilds()
        withNoGrantViewToAll {
            asFixedAccount(chatUser()) {
                val steps = chartTurn(project.name)
                val result = steps.result("c3")
                assertTrue(result.path("valid").asBoolean(), "Valid: $result")
                assertFalse(result.path("rows").isNumber && result.path("rows").asInt() > 0, "No rows: $result")
                assertEquals(0, result.path("sample").size())
                assertFalse(result.toString().contains("1.1"), "No build: $result")
            }
        }
    }

    @Test
    fun `The chart of the demo conversation is valid`() {
        // `scripts/dev-stack.sh` points the mock provider at it (#2309)
        val demo = Path.of("..", "compose", "ai", "demo-chat-script.json").toAbsolutePath().normalize()
        val call = Files.readString(demo).parseAsJson()
            .path("default")
            .flatMap { it.path("toolCalls") }
            .firstOrNull { it.path("name").asString() == RenderChartAITool.NAME }
        assertNotNull(call, "The demo conversation draws a chart")
        val result = asAdmin { renderChartAITool.execute(call.path("arguments")) }
        assertTrue(result.path("valid").asBoolean(), "Valid: $result")
    }
}
