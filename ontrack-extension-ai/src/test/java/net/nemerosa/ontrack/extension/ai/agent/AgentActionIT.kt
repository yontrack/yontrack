package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.extension.general.AgentsAdmittedProperty
import net.nemerosa.ontrack.extension.general.AgentsAdmittedPropertyType
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.AgentTestSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.events.EventQueryService
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The write tools run through the agent-action service (#2304): in `auto` mode, each write creates
 * its entity and an `EXECUTED` action; a refusal gives a `FAILED` action; the read-only mode refuses
 * the write and records nothing. The confirm mode is `AgentActionConfirmIT`. The AI assistant is disabled (the default).
 *
 * Not transactional: a tool runs on a thread of its own, and must find what the test created.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AgentActionIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var agentActionService: AgentActionService

    @Autowired
    private lateinit var agentActionServiceImpl: AgentActionServiceImpl

    @Autowired
    private lateinit var agentActionRepository: AgentActionRepository

    @Autowired
    private lateinit var agentWriteModeService: AgentWriteModeService

    @Autowired
    private lateinit var agentTestSupport: AgentTestSupport

    @Autowired
    private lateinit var eventQueryService: EventQueryService

    private fun withCeiling(ceiling: AgentWriteMode = AgentWriteMode.AUTO, code: () -> Unit) {
        withSettings<AgentWriteModeSettings> {
            asAdmin { settingsManagerService.saveSettings(AgentWriteModeSettings(mcp = ceiling)) }
            code()
        }
    }

    /**
     * An account with a global role, in the given mode
     */
    private fun writer(role: String = Roles.GLOBAL_AUTOMATION, mode: AgentWriteMode = AgentWriteMode.AUTO): Account {
        val account = asAdmin { doCreateAccountWithGlobalRole(role) }
        asFixedAccount(account).call { agentWriteModeService.setWriteMode(AgentChannel.MCP, mode) }
        return account
    }

    private fun doWrite(tool: String, vararg input: Pair<String, Any?>): AgentActionResult =
        agentActionService.run(AgentChannel.MCP, tool, mapOf(*input).asJson(), AgentActionContext(clientName = "test-client"))

    private fun Account.write(tool: String, vararg input: Pair<String, Any?>): AgentActionResult =
        asFixedAccount(this).call { doWrite(tool, *input) }

    private fun AgentActionResult.executed(): Pair<JsonNode, AgentAction> {
        assertIs<AIToolOutcome.Success>(outcome, "Succeeds: $outcome")
        val action = assertNotNull(agentActionRepository.findById(assertNotNull(actionId)))
        assertEquals(AgentActionStatus.EXECUTED, action.status)
        assertNotNull(action.executed)
        assertNull(action.error)
        return outcome.result to action
    }

    private fun AgentActionResult.failed(): Pair<String, AgentAction> {
        assertIs<AIToolOutcome.Failure>(outcome, "Fails: $outcome")
        val action = assertNotNull(agentActionRepository.findById(assertNotNull(actionId)))
        assertEquals(AgentActionStatus.FAILED, action.status)
        assertEquals(outcome.message, action.error)
        return outcome.message to action
    }

    @Test
    fun `create_project in auto mode creates the project and an executed action`() {
        withCeiling {
            val account = writer()
            val name = uid("p-")
            val (result, action) = account.write("create_project", "name" to name, "description" to "By an agent").executed()
            assertEquals(name, result.path("name").asString())
            assertEquals("By an agent", result.path("description").asString())
            assertNotNull(asAdmin { structureService.findProjectByName(name).orElse(null) })
            // The action
            assertEquals(account.id(), action.accountId)
            assertEquals(account.id(), action.ownerId)
            assertEquals(AgentChannel.MCP, action.channel)
            assertEquals("create_project", action.tool)
            assertEquals(name, action.arguments.path("name").asString())
            assertEquals("Create the project $name", action.summary)
            assertEquals("test-client", action.clientName)
            assertEquals(64, action.hash.length)
            assertNull(action.projectId, "The project did not exist when the action was asked for")
            assertNull(action.decidedBy, "Decided by the mode")
            assertTrue(result.toString() in action.result!!)
        }
    }

    @Test
    fun `create_branch, create_build, create_validation_stamp, create_promotion_level, create_validation_run, promote_build and set_build_links in auto mode`() {
        val project = asAdmin { project() }
        lateinit var target: net.nemerosa.ontrack.model.structure.Build
        asAdmin { project { branch { target = build("1.0") } } }
        withCeiling {
            val account = writer()
            // Branch
            val (branch, branchAction) = account.write(
                "create_branch", "project" to project.name, "name" to "main"
            ).executed()
            assertEquals("main", branch.path("name").asString())
            assertEquals(project.name, branch.path("project").path("name").asString())
            assertEquals(project.id(), branchAction.projectId)
            // Build
            val (build, buildAction) = account.write(
                "create_build", "project" to project.name, "branch" to "main", "name" to "1.4.2"
            ).executed()
            assertEquals("1.4.2", build.path("name").asString())
            assertEquals("main", build.path("branch").path("name").asString())
            assertEquals("Create the build 1.4.2 on the branch main of ${project.name}", buildAction.summary)
            // Validation stamp
            val (vs, _) = account.write(
                "create_validation_stamp", "project" to project.name, "branch" to "main", "name" to "unit-tests"
            ).executed()
            assertEquals("unit-tests", vs.path("name").asString())
            // Promotion level
            val (pl, _) = account.write(
                "create_promotion_level", "project" to project.name, "branch" to "main", "name" to "GOLD"
            ).executed()
            assertEquals("GOLD", pl.path("name").asString())
            assertEquals("main", pl.path("branch").path("name").asString())
            // Validation run
            val (run, _) = account.write(
                "create_validation_run",
                "project" to project.name, "branch" to "main", "build" to "1.4.2",
                "validationStamp" to "unit-tests", "status" to "PASSED",
            ).executed()
            assertEquals("PASSED", run.path("lastStatus").path("statusID").path("id").asString())
            // Promotion
            val (promotion, promotionAction) = account.write(
                "promote_build",
                "project" to project.name, "branch" to "main", "build" to "1.4.2", "promotion" to "GOLD",
            ).executed()
            assertEquals("GOLD", promotion.path("promotionLevel").path("name").asString())
            assertEquals("Promote the build 1.4.2 of ${project.name}/main to GOLD", promotionAction.summary)
            // Links
            val (links, linksAction) = account.write(
                "set_build_links",
                "fromProject" to project.name, "fromBuild" to "1.4.2",
                "links" to listOf(mapOf("project" to target.project.name, "build" to "1.0")),
            ).executed()
            assertEquals("Build links updated successfully.", links.asString())
            assertEquals(project.id(), linksAction.projectId)
            // Everything is there
            val created = asAdmin { assertNotNull(structureService.findBuildByName(project.name, "main", "1.4.2").orElse(null)) }
            asAdmin {
                assertEquals(
                    ValidationRunStatusID.STATUS_PASSED.id,
                    structureService.getValidationRunsForBuild(created.id, 0, 10).first().lastStatusId,
                )
                assertEquals(1, structureService.getPromotionRunsForBuild(created.id).size)
            }
            val used = asAdmin {
                run(
                    """{ build(id: ${created.id()}) { usingQualified { pageItems { build { name } } } } }"""
                )
            }.path("build").path("usingQualified").path("pageItems")
            assertEquals(1, used.size())
            assertEquals(target.name, used.path(0).path("build").path("name").asString())
        }
    }

    @Test
    fun `A permission refusal gives a failed action and an error result`() {
        val project = asAdmin { project() }
        withCeiling {
            val account = writer(role = Roles.GLOBAL_READ_ONLY)
            val (message, action) = account.write(
                "create_branch", "project" to project.name, "name" to "main"
            ).failed()
            assertTrue(message.isNotBlank())
            assertEquals(project.id(), action.projectId)
            assertNull(asAdmin { structureService.findBranchByName(project.name, "main").orElse(null) })
            // The event
            val event = asAdmin { eventQueryService.getLastEvent(project, AgentActionEvents.AGENT_ACTION_FAILED) }
            assertNotNull(event)
            assertEquals(action.id, event.getValue(AgentActionEvents.EVENT_ACTION))
            assertEquals(message, event.getValue(AgentActionEvents.EVENT_ERROR))
        }
    }

    @Test
    fun `An executed action posts its event on its project`() {
        lateinit var branch: net.nemerosa.ontrack.model.structure.Branch
        asAdmin { project { branch = branch() } }
        withCeiling {
            val account = writer()
            val (_, action) = account.write(
                "create_build", "project" to branch.project.name, "branch" to branch.name, "name" to "1.0"
            ).executed()
            val event = asAdmin { eventQueryService.getLastEvent(branch.project, AgentActionEvents.AGENT_ACTION_EXECUTED) }
            assertNotNull(event)
            assertEquals(action.id, event.getValue(AgentActionEvents.EVENT_ACTION))
            assertEquals(account.email, event.getValue(AgentActionEvents.EVENT_ACCOUNT))
            assertEquals("MCP", event.getValue(AgentActionEvents.EVENT_CHANNEL))
            assertEquals("create_build", event.getValue(AgentActionEvents.EVENT_TOOL))
            assertEquals(action.summary, event.getValue(AgentActionEvents.EVENT_SUMMARY))
        }
    }

    @Test
    fun `An agent promoting on a level not admitting agents is refused, and on one admitting them promotes`() {
        val owner = asAdmin { doCreateAccountWithGlobalRole(Roles.GLOBAL_AUTOMATION) }
        val agent = agentTestSupport.registerAgent(owner)
        lateinit var build: net.nemerosa.ontrack.model.structure.Build
        lateinit var pl: net.nemerosa.ontrack.model.structure.PromotionLevel
        asAdmin { project { branch { pl = promotionLevel("GOLD"); build = build("1.0") } } }
        val branchName = build.branch.name
        withCeiling {
            asFixedAccount(owner).call {
                agentWriteModeService.setWriteMode(AgentChannel.MCP, AgentWriteMode.AUTO, agentId = agent.account.id())
            }
            val input = arrayOf(
                "project" to build.project.name, "branch" to branchName, "build" to "1.0", "promotion" to "GOLD"
            )
            val (message, action) = agentTestSupport.withToken(agent.token, sessionId = "session-1", sessionLink = "https://example.com/session-1") {
                doWrite("promote_build", *input)
            }.failed()
            assertTrue("does not admit agents" in message, message)
            assertEquals(agent.account.id(), action.accountId)
            assertEquals(owner.id(), action.ownerId)
            assertEquals("session-1", action.agentSession)
            assertEquals("https://example.com/session-1", action.agentSessionLink)
            assertTrue(asAdmin { structureService.getPromotionRunsForBuild(build.id).isEmpty() })
            // Admitting agents
            asAdmin { setProperty(pl, AgentsAdmittedPropertyType::class.java, AgentsAdmittedProperty()) }
            agentTestSupport.withToken(agent.token) { doWrite("promote_build", *input) }.executed()
            assertEquals(1, asAdmin { structureService.getPromotionRunsForBuild(build.id).size })
        }
    }

    @Test
    fun `In read-only mode, a write is refused and not recorded`() {
        withCeiling {
            listOf(AgentWriteMode.READ_ONLY).forEach { mode ->
                val account = writer(mode = mode)
                val name = uid("p-")
                val result = account.write("create_project", "name" to name)
                val outcome = assertIs<AIToolOutcome.Failure>(result.outcome)
                assertEquals(
                    "Writes are not enabled for your account on this channel (mode: ${mode.label}). Change it in your Yontrack profile.",
                    outcome.message,
                )
                assertNull(result.actionId)
                assertTrue(agentActionRepository.findByAccount(account.id()).isEmpty())
                assertNull(asAdmin { structureService.findProjectByName(name).orElse(null) })
            }
        }
    }

    @Test
    fun `Under a read-only ceiling, an account in auto mode cannot write`() {
        val account = withCeilingThen(AgentWriteMode.AUTO) { writer() }
        withCeiling(AgentWriteMode.READ_ONLY) {
            val outcome = assertIs<AIToolOutcome.Failure>(account.write("create_project", "name" to uid("p-")).outcome)
            assertTrue("mode: read-only" in outcome.message)
        }
    }

    @Test
    fun `A read-only caller cannot write, whatever its mode`() {
        withCeiling {
            val account = writer()
            val result = asFixedAccount(account).call {
                securityService.asReadOnly { doWrite("create_project", "name" to uid("p-")) }
            }
            val outcome = assertIs<AIToolOutcome.Failure>(result.outcome)
            assertTrue("mode: read-only" in outcome.message)
        }
    }

    @Test
    fun `An invalid input is refused and not recorded`() {
        withCeiling {
            val account = writer()
            val result = account.write("create_project", "description" to "No name")
            val outcome = assertIs<AIToolOutcome.Failure>(result.outcome)
            assertTrue(outcome.message.startsWith("Invalid input for the tool `create_project`"), outcome.message)
            assertNull(result.actionId)
        }
    }

    @Test
    fun `The purge removes the old actions only`() {
        withCeiling {
            val account = writer()
            val (_, old) = account.write("create_project", "name" to uid("p-")).executed()
            val (_, recent) = account.write("create_project", "name" to uid("p-")).executed()
            // Ageing the first one
            agentActionRepository.create(
                old.copy(id = java.util.UUID.randomUUID().toString(), created = Time.now().minusDays(31))
            )
            val aged = agentActionRepository.findByAccount(account.id()).first { it.created < Time.now().minusDays(30) }
            agentActionServiceImpl.purge(Time.now())
            assertNull(agentActionRepository.findById(aged.id), "Older than the retention: deleted")
            assertNotNull(agentActionRepository.findById(old.id), "Recent: kept")
            assertNotNull(agentActionRepository.findById(recent.id), "Recent: kept")
        }
    }

    private fun <T> withCeilingThen(ceiling: AgentWriteMode, code: () -> T): T {
        var result: T? = null
        withCeiling(ceiling) { result = code() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
