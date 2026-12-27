package net.nemerosa.ontrack.extension.ai.agent

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.extension.general.AgentsAdmittedProperty
import net.nemerosa.ontrack.extension.general.AgentsAdmittedPropertyType
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.AgentTestSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.events.EventQueryService
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.access.AccessDeniedException
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The confirm mode (#2305): a write is recorded `PENDING` and changes nothing; its owner approves it -
 * Yontrack then runs the stored call as its requester - or rejects it; it expires otherwise. The AI
 * assistant is disabled (the default).
 *
 * Not transactional: a tool runs on a thread of its own, and must find what the test created.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AgentActionConfirmIT : AbstractQLKTITSupport() {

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

    @Autowired
    private lateinit var toolExecutor: AIToolExecutor

    private fun withCeiling(ceiling: AgentWriteMode = AgentWriteMode.CONFIRM, code: () -> Unit) {
        withSettings<AgentWriteModeSettings> {
            setCeiling(ceiling)
            code()
        }
    }

    private fun setCeiling(ceiling: AgentWriteMode) {
        asAdmin { settingsManagerService.saveSettings(AgentWriteModeSettings(mcp = ceiling)) }
    }

    private fun writer(role: String = Roles.GLOBAL_AUTOMATION, mode: AgentWriteMode = AgentWriteMode.CONFIRM): Account {
        val account = asAdmin { doCreateAccountWithGlobalRole(role) }
        asFixedAccount(account).call { agentWriteModeService.setWriteMode(AgentChannel.MCP, mode) }
        return account
    }

    private fun Account.write(tool: String, vararg input: Pair<String, Any?>): AgentActionResult =
        asFixedAccount(this).call {
            agentActionService.run(AgentChannel.MCP, tool, mapOf(*input).asJson(), AgentActionContext(clientName = "test-client"))
        }

    private fun Account.createBuild(branch: Branch, name: String = "1.0"): String {
        val result = write("create_build", "project" to branch.project.name, "branch" to branch.name, "name" to name)
        assertTrue(result.pending)
        val outcome = assertIs<AIToolOutcome.Success>(result.outcome)
        assertEquals("pending", outcome.result.path("status").asString())
        return assertNotNull(result.actionId)
    }

    private fun findBuild(branch: Branch, name: String = "1.0"): Build? =
        asAdmin { structureService.findBuildByName(branch.project.name, branch.name, name).orElse(null) }

    private fun newBranch(): Branch {
        lateinit var branch: Branch
        asAdmin { project { branch = branch() } }
        return branch
    }

    private fun action(id: String): AgentAction = assertNotNull(agentActionRepository.findById(id))

    @Test
    fun `A write in confirm mode creates a pending action and changes nothing`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val result = account.write("create_build", "project" to branch.project.name, "branch" to branch.name, "name" to "1.0")
            assertTrue(result.pending)
            val outcome = assertIs<AIToolOutcome.Success>(result.outcome).result
            val id = assertNotNull(result.actionId)
            assertEquals("pending", outcome.path("status").asString())
            assertEquals(id, outcome.path("id").asString())
            assertEquals("Create the build 1.0 on the branch ${branch.name} of ${branch.project.name}", outcome.path("summary").asString())
            assertTrue(outcome.path("url").asString().endsWith("/extension/ai/agent-actions?id=$id"))
            assertTrue(outcome.path("expiresAt").asString().isNotBlank())
            assertTrue("get_pending_action" in result.instructions!!)
            assertNull(findBuild(branch), "Nothing created")
            val action = action(id)
            assertEquals(AgentActionStatus.PENDING, action.status)
            assertNull(action.decided)
            assertNotNull(action.expires)
            assertTrue(action.expires > action.created)
            assertEquals(account.email, action.actor?.account)
            // Listed as pending, counted
            asFixedAccount(account).call {
                assertEquals(listOf(id), agentActionService.getPendingActions().map { it.action.id })
                assertEquals(1, agentActionService.getPendingCount())
            }
        }
    }

    @Test
    fun `Approval runs the stored call once, and a second approval is refused`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch)
            val approved = asFixedAccount(account).call { agentActionService.approve(id) }
            assertEquals(AgentActionStatus.EXECUTED, approved.action.status)
            assertEquals(account.email, approved.decidedBy)
            assertNotNull(approved.action.decided)
            assertNotNull(approved.action.executed)
            assertTrue(approved.action.result!!.contains("\"1.0\""))
            assertNotNull(findBuild(branch), "Built")
            // Events
            val approvedEvent = asAdmin { eventQueryService.getLastEvent(branch.project, AgentActionEvents.AGENT_ACTION_APPROVED) }
            assertNotNull(approvedEvent)
            assertEquals(id, approvedEvent.getValue(AgentActionEvents.EVENT_ACTION))
            assertEquals(account.email, approvedEvent.getValue(AgentActionEvents.EVENT_DECIDED_BY))
            val executedEvent = asAdmin { eventQueryService.getLastEvent(branch.project, AgentActionEvents.AGENT_ACTION_EXECUTED) }
            assertEquals(id, executedEvent?.getValue(AgentActionEvents.EVENT_ACTION))
            // Once only
            val ex = assertThrows<AgentActionAlreadyDecidedException> {
                asFixedAccount(account).call { agentActionService.approve(id) }
            }
            assertEquals("The agent action is already executed: it is decided once only.", ex.message)
            assertEquals(1, asAdmin { structureService.getBuildCount(branch) })
            // No longer pending
            asFixedAccount(account).call { assertEquals(0, agentActionService.getPendingCount()) }
        }
    }

    @Test
    fun `Another user cannot approve, nor an administrator`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch)
            val other = writer()
            assertThrows<AgentActionNotFoundException> {
                asFixedAccount(other).call { agentActionService.approve(id) }
            }
            assertThrows<AgentActionNotFoundException> {
                asAdmin { agentActionService.approve(id) }
            }
            assertThrows<AgentActionNotFoundException> {
                asAdmin { agentActionService.reject(id) }
            }
            assertEquals(AgentActionStatus.PENDING, action(id).status)
            assertNull(findBuild(branch))
        }
    }

    @Test
    fun `A read-only caller cannot approve its own action`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch)
            assertThrows<AgentActionDecisionByAgentException> {
                asFixedAccount(account).call { securityService.asReadOnly { agentActionService.approve(id) } }
            }
            assertEquals(AgentActionStatus.PENDING, action(id).status)
        }
    }

    @Test
    fun `Rejection - the action never runs, and cannot be approved any more`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch)
            val rejected = asFixedAccount(account).call { agentActionService.reject(id) }
            assertEquals(AgentActionStatus.REJECTED, rejected.action.status)
            assertEquals(account.email, rejected.decidedBy)
            assertNull(rejected.action.executed)
            assertNull(findBuild(branch))
            val event = asAdmin { eventQueryService.getLastEvent(branch.project, AgentActionEvents.AGENT_ACTION_REJECTED) }
            assertEquals(id, event?.getValue(AgentActionEvents.EVENT_ACTION))
            assertThrows<AgentActionAlreadyDecidedException> {
                asFixedAccount(account).call { agentActionService.approve(id) }
            }
        }
    }

    @Test
    fun `An approval after the expiry is refused, even before the job runs`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch)
            // The same action, already past its expiry
            val past = action(id).copy(
                id = UUID.randomUUID().toString(),
                created = Time.now().minusMinutes(20),
                expires = Time.now().minusMinutes(10),
            )
            agentActionRepository.create(past)
            val ex = assertThrows<AgentActionExpiredException> {
                asFixedAccount(account).call { agentActionService.approve(past.id) }
            }
            assertTrue("expired" in ex.message!!)
            assertEquals(AgentActionStatus.EXPIRED, action(past.id).status)
            assertNull(findBuild(branch))
            // Not listed as pending
            asFixedAccount(account).call {
                assertEquals(listOf(id), agentActionService.getPendingActions().map { it.action.id })
            }
        }
    }

    @Test
    fun `The job marks the pending actions past their expiry`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch)
            // Not yet
            agentActionServiceImpl.expire(Time.now())
            assertEquals(AgentActionStatus.PENDING, action(id).status)
            // Later
            assertTrue(agentActionServiceImpl.expire(Time.now().plusMinutes(11)) >= 1)
            assertEquals(AgentActionStatus.EXPIRED, action(id).status)
            val event = asAdmin { eventQueryService.getLastEvent(branch.project, AgentActionEvents.AGENT_ACTION_EXPIRED) }
            assertEquals(id, event?.getValue(AgentActionEvents.EVENT_ACTION))
            assertThrows<AgentActionAlreadyDecidedException> {
                asFixedAccount(account).call { agentActionService.approve(id) }
            }
        }
    }

    @Test
    fun `An approval is refused once the ceiling is lowered to read-only, the action staying pending`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch)
            setCeiling(AgentWriteMode.READ_ONLY)
            val ex = assertThrows<AgentActionWritesNotEnabledException> {
                asFixedAccount(account).call { agentActionService.approve(id) }
            }
            assertTrue("mode: read-only" in ex.message!!)
            assertEquals(AgentActionStatus.PENDING, action(id).status)
            assertNull(findBuild(branch))
        }
    }

    @Test
    fun `An approval is refused once the mode of the requester is lowered to read-only`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch)
            asFixedAccount(account).call { agentWriteModeService.setWriteMode(AgentChannel.MCP, AgentWriteMode.READ_ONLY) }
            assertThrows<AgentActionWritesNotEnabledException> {
                asFixedAccount(account).call { agentActionService.approve(id) }
            }
            assertNull(findBuild(branch))
        }
    }

    @Test
    fun `A run failing on approval gives a failed action`() {
        val branch = newBranch()
        withCeiling {
            // May not create a branch
            val account = writer(role = Roles.GLOBAL_READ_ONLY)
            val result = account.write("create_branch", "project" to branch.project.name, "name" to "other")
            val id = assertNotNull(result.actionId)
            val approved = asFixedAccount(account).call { agentActionService.approve(id) }
            assertEquals(AgentActionStatus.FAILED, approved.action.status)
            assertTrue(approved.action.error!!.isNotBlank())
            assertNull(asAdmin { structureService.findBranchByName(branch.project.name, "other").orElse(null) })
            val event = asAdmin { eventQueryService.getLastEvent(branch.project, AgentActionEvents.AGENT_ACTION_FAILED) }
            assertEquals(id, event?.getValue(AgentActionEvents.EVENT_ACTION))
        }
    }

    @Test
    fun `An agent's pending action is approved by its owner and runs as the agent, refused to others and to the agent`() {
        val owner = asAdmin { doCreateAccountWithGlobalRole(Roles.GLOBAL_AUTOMATION) }
        val agent = agentTestSupport.registerAgent(owner)
        lateinit var build: Build
        lateinit var pl: PromotionLevel
        asAdmin { project { branch { pl = promotionLevel("GOLD"); build = build("1.0") } } }
        asAdmin { setProperty(pl, AgentsAdmittedPropertyType::class.java, AgentsAdmittedProperty()) }
        withCeiling {
            asFixedAccount(owner).call {
                agentWriteModeService.setWriteMode(AgentChannel.MCP, AgentWriteMode.CONFIRM, agentId = agent.account.id())
            }
            val input = mapOf(
                "project" to build.project.name, "branch" to build.branch.name, "build" to "1.0", "promotion" to "GOLD"
            ).asJson()
            val result = agentTestSupport.withToken(agent.token, sessionId = "session-1", sessionLink = "https://example.com/session-1") {
                agentActionService.run(AgentChannel.MCP, "promote_build", input, AgentActionContext(clientName = "claude-code"))
            }
            assertTrue(result.pending)
            val id = assertNotNull(result.actionId)
            val action = action(id)
            assertEquals(agent.account.id(), action.accountId)
            assertEquals(owner.id(), action.ownerId)
            // Listed for the owner
            asFixedAccount(owner).call {
                assertEquals(listOf(id), agentActionService.getPendingActions().map { it.action.id })
                assertEquals(1, agentActionService.getPendingCount())
            }
            // The agent cannot approve
            assertThrows<AgentActionDecisionByAgentException> {
                agentTestSupport.withToken(agent.token) { agentActionService.approve(id) }
            }
            // Nor another user, nor an administrator
            val other = writer()
            assertThrows<AgentActionNotFoundException> { asFixedAccount(other).call { agentActionService.approve(id) } }
            assertThrows<AgentActionNotFoundException> { asAdmin { agentActionService.approve(id) } }
            // The owner
            val approved = asFixedAccount(owner).call { agentActionService.approve(id) }
            assertEquals(AgentActionStatus.EXECUTED, approved.action.status, approved.action.error)
            assertEquals(owner.email, approved.decidedBy)
            val runs = asAdmin { structureService.getPromotionRunsForBuild(build.id) }
            assertEquals(1, runs.size)
            // Signed by the agent, with its session
            assertEquals(agent.account.email, runs.first().signature.user.name)
        }
    }

    @Test
    fun `The pending response of a write gives the action, and is found again while it is pending`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val result = account.write("create_build", "project" to branch.project.name, "branch" to branch.name, "name" to "1.0")
            val id = assertNotNull(result.actionId)
            val pending = assertNotNull(result.pendingAction)
            assertEquals(id, pending.id)
            assertEquals("pending", pending.status)
            assertEquals("Create the build 1.0 on the branch ${branch.name} of ${branch.project.name}", pending.summary)
            // Found again, as the requester
            val again = assertNotNull(asFixedAccount(account).call { agentActionService.findPending(id) })
            assertTrue(again.pending)
            assertEquals(id, again.actionId)
            val found = assertNotNull(again.pendingAction)
            // The expiry read back from the database, at its precision
            assertEquals(pending.copy(expiresAt = pending.expiresAt.take(19)), found.copy(expiresAt = found.expiresAt.take(19)))
            assertEquals(result.instructions, again.instructions)
            assertEquals(id, assertIs<AIToolOutcome.Success>(again.outcome).result.path("id").asString())
            // Not by someone else
            assertNull(asFixedAccount(writer()).call { agentActionService.findPending(id) })
            // Not once decided
            asFixedAccount(account).call { agentActionService.reject(id) }
            assertNull(asFixedAccount(account).call { agentActionService.findPending(id) })
        }
    }

    @Test
    fun `get_pending_action returns the caller's own actions only`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch)
            val own = asFixedAccount(account).call {
                securityService.asReadOnly { toolExecutor.call("get_pending_action", mapOf("id" to id).asJson()) }
            }
            val json = assertIs<AIToolOutcome.Success>(own).result
            assertEquals(id, json.path("id").asString())
            assertEquals("pending", json.path("status").asString())
            assertEquals("create_build", json.path("tool").asString())
            assertTrue(json.path("expiresAt").asString().isNotBlank())
            // Someone else
            val other = writer()
            val refused = asFixedAccount(other).call {
                securityService.asReadOnly { toolExecutor.call("get_pending_action", mapOf("id" to id).asJson()) }
            }
            assertEquals("No agent action `$id` asked for by you.", assertIs<AIToolOutcome.Failure>(refused).message)
            // Once executed
            asFixedAccount(account).call { agentActionService.approve(id) }
            val executed = asFixedAccount(account).call {
                securityService.asReadOnly { toolExecutor.call("get_pending_action", mapOf("id" to id).asJson()) }
            }
            val done = assertIs<AIToolOutcome.Success>(executed).result
            assertEquals("executed", done.path("status").asString())
            assertEquals(account.email, done.path("decision").path("by").asString())
            assertEquals("1.0", done.path("result").path("name").asString())
        }
    }

    @Test
    fun `The audit needs AgentActionsAudit and lists everyone's actions, filtered`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch, name = uid("b-"))
            assertThrows<AccessDeniedException> {
                asFixedAccount(account).call { agentActionService.audit(AgentActionAuditFilter(), 0, 20) }
            }
            val page = asAdmin {
                agentActionService.audit(AgentActionAuditFilter(owner = account.email, status = AgentActionStatus.PENDING), 0, 20)
            }
            assertEquals(1, page.total)
            assertEquals(id, page.items.single().action.id)
            assertEquals(branch.project.name, page.items.single().project)
            val byProject = asAdmin { agentActionService.audit(AgentActionAuditFilter(project = branch.project.name), 0, 20) }
            assertEquals(listOf(id), byProject.items.map { it.action.id })
            val none = asAdmin {
                agentActionService.audit(AgentActionAuditFilter(owner = account.email, status = AgentActionStatus.EXECUTED), 0, 20)
            }
            assertEquals(0, none.total)
        }
    }

    @Test
    fun `The history lists the last 7 days of the current user, filtered by status`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val approvedId = account.createBuild(branch, name = "1.0")
            val rejectedId = account.createBuild(branch, name = "2.0")
            asFixedAccount(account).call {
                agentActionService.approve(approvedId)
                agentActionService.reject(rejectedId)
            }
            // An old one
            agentActionRepository.create(
                action(rejectedId).copy(id = UUID.randomUUID().toString(), created = Time.now().minusDays(8))
            )
            asFixedAccount(account).call {
                assertEquals(setOf(approvedId, rejectedId), agentActionService.getHistory(null).map { it.action.id }.toSet())
                assertEquals(listOf(rejectedId), agentActionService.getHistory(AgentActionStatus.REJECTED).map { it.action.id })
            }
        }
    }

    @Test
    fun `Through GraphQL - the pending actions, their approval, the audit, and no channel without the MCP server`() {
        val branch = newBranch()
        withCeiling {
            val account = writer()
            val id = account.createBuild(branch, name = "3.0")
            asFixedAccount(account).call {
                val data = run("{ pendingAgentActions { id tool status agent account project expiresAt } agentActionsSummary { available pendingCount } }")
                val pending = data.path("pendingAgentActions")
                assertEquals(id, pending.path(0).path("id").asString())
                assertEquals("create_build", pending.path(0).path("tool").asString())
                assertEquals(branch.project.name, pending.path(0).path("project").asString())
                // No module serves a channel here: ontrack-extension-mcp is not on the classpath
                assertEquals(false, data.path("agentActionsSummary").path("available").asBoolean())
                assertEquals(0, data.path("agentActionsSummary").path("pendingCount").asInt())
                val approval = run(
                    """mutation { approveAgentAction(input: {id: "$id"}) { errors { message } action { status decidedBy } } }"""
                ).path("approveAgentAction")
                assertEquals(0, approval.path("errors").size(), approval.toString())
                assertEquals("EXECUTED", approval.path("action").path("status").asString())
                assertEquals(account.email, approval.path("action").path("decidedBy").asString())
                val again = run(
                    """mutation { approveAgentAction(input: {id: "$id"}) { errors { message } } }"""
                ).path("approveAgentAction")
                assertEquals(
                    "The agent action is already executed: it is decided once only.",
                    again.path("errors").path(0).path("message").asString(),
                )
            }
            val audit = asAdmin {
                run("""{ agentActionsAudit(filter: {project: "${branch.project.name}"}, size: 1) { pageInfo { totalSize nextPage { offset } } pageItems { id status } } }""")
            }.path("agentActionsAudit")
            assertEquals(1, audit.path("pageInfo").path("totalSize").asInt())
            assertEquals(id, audit.path("pageItems").path(0).path("id").asString())
            assertTrue(audit.path("pageInfo").path("nextPage").isNull)
        }
    }
}
