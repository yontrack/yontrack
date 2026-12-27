package net.nemerosa.ontrack.boot.mcp

import net.nemerosa.ontrack.boot.Application
import net.nemerosa.ontrack.extension.ai.agent.AgentActionRepository
import net.nemerosa.ontrack.extension.ai.agent.AgentActionStatus
import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteMode
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeService
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeSettings
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Branch
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The write modes of the MCP server over HTTP (#2304, #2305): the write tools listed in `confirm`
 * and `auto` only, a write recorded as an agent action - run in `auto`, pending in `confirm` - and
 * the ceiling lowered taking effect on the next request.
 */
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "ontrack.config.extension.mcp.enabled=true",
    ],
)
class MCPServerWriteHttpIT : AbstractMCPHttpIT() {

    @Autowired
    private lateinit var agentWriteModeService: AgentWriteModeService

    @Autowired
    private lateinit var agentActionRepository: AgentActionRepository

    private fun setCeiling(ceiling: AgentWriteMode) {
        asAdmin { settingsManagerService.saveSettings(AgentWriteModeSettings(mcp = ceiling)) }
    }

    private fun withCeiling(ceiling: AgentWriteMode, code: () -> Unit) {
        withSettings<AgentWriteModeSettings> {
            setCeiling(ceiling)
            code()
        }
    }

    /**
     * An account which may write - `AUTOMATION` - and use the MCP server - `AI_ASSISTANT_USER`,
     * through a group, an account having one global role only
     */
    private fun writer(mode: AgentWriteMode): Account {
        val account = asAdmin {
            doCreateAccount(doCreateAccountGroupWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER)).also {
                accountService.saveGlobalPermission(
                    PermissionTargetType.ACCOUNT,
                    it.id(),
                    PermissionInput(Roles.GLOBAL_AUTOMATION),
                )
            }
        }
        asFixedAccount(account).call { agentWriteModeService.setWriteMode(AgentChannel.MCP, mode) }
        return account
    }

    private fun client(account: Account, userAgent: String) =
        MCPHttpClient(port, mapOf("X-Ontrack-Token" to token(account), "User-Agent" to userAgent))

    private fun toolNames(client: MCPHttpClient): List<String> =
        client.listTools().values().map { it.path("name").asString() }

    @Test
    fun `In read-only mode, no write tool is listed, and a write is refused`() {
        withCeiling(AgentWriteMode.AUTO) {
            val account = account(role = Roles.GLOBAL_AUTOMATION)
            val client = client(account, "test-client/1.0")
            val names = toolNames(client)
            assertTrue("list_projects" in names)
            assertFalse("create_build" in names, "No write tool: $names")
            val result = client.callTool("create_project", mapOf("name" to "p"))
            assertTrue(result.path("isError").asBoolean())
            assertEquals(
                "Writes are not enabled for your account on this channel (mode: read-only). Change it in your Yontrack profile.",
                result.path("content").path(0).path("text").asString(),
            )
        }
    }

    @Test
    fun `In auto mode, the write tools are listed, create_build creates the build and records the action`() {
        lateinit var branch: Branch
        asAdmin { project { branch = branch() } }
        withCeiling(AgentWriteMode.AUTO) {
            val account = writer(AgentWriteMode.AUTO)
            val client = client(account, "test-client/1.0")
            val tools = client.listTools().values().associateBy { it.path("name").asString() }
            listOf(
                "create_project", "create_branch", "create_build", "create_validation_stamp",
                "create_validation_run", "create_promotion_level", "promote_build", "set_build_links",
            ).forEach { name ->
                val tool = assertNotNull(tools[name], "Write tool $name listed")
                assertFalse(tool.path("annotations").path("readOnlyHint").asBoolean(true), "$name is not read-only")
                assertFalse(tool.path("annotations").path("destructiveHint").asBoolean(true), "$name is not destructive")
            }
            assertTrue(tools.getValue("list_projects").path("annotations").path("readOnlyHint").asBoolean())
            // Creating a build
            val result = client.callTool(
                "create_build",
                mapOf("project" to branch.project.name, "branch" to branch.name, "name" to "1.0"),
            )
            assertFalse(result.path("isError").asBoolean(false), "$result")
            val build = result.path("content").path(0).path("text").asString().parseAsJson()
            assertEquals("1.0", build.path("name").asString())
            assertNotNull(asAdmin { structureService.findBuildByName(branch.project.name, branch.name, "1.0").orElse(null) })
            // The action
            val action = agentActionRepository.findByAccount(account.id()).single()
            assertEquals(AgentActionStatus.EXECUTED, action.status)
            assertEquals("create_build", action.tool)
            assertEquals("test-client/1.0", action.clientName)
            assertEquals(branch.project.id(), action.projectId)
        }
    }

    @Test
    fun `Lowering the ceiling hides the write tools on the next request, and refuses the writes`() {
        withCeiling(AgentWriteMode.AUTO) {
            val account = writer(AgentWriteMode.AUTO)
            val client = client(account, "test-client/1.0")
            assertTrue("create_project" in toolNames(client))
            setCeiling(AgentWriteMode.READ_ONLY)
            assertFalse("create_project" in toolNames(client))
            val result = client.callTool("create_project", mapOf("name" to "p"))
            assertTrue(result.path("isError").asBoolean())
            assertEquals(
                "Writes are not enabled for your account on this channel (mode: read-only). Change it in your Yontrack profile.",
                result.path("content").path(0).path("text").asString(),
            )
            assertTrue(agentActionRepository.findByAccount(account.id()).isEmpty())
        }
    }

    @Test
    fun `A read-only token lists no write tool, whatever the mode`() {
        withCeiling(AgentWriteMode.AUTO) {
            val account = writer(AgentWriteMode.AUTO)
            val client = MCPHttpClient.token(port, token(account, readOnly = true))
            assertFalse("create_project" in toolNames(client))
        }
    }

    @Test
    fun `In confirm mode, the write tools are listed, a write returns a pending action and changes nothing`() {
        lateinit var branch: Branch
        asAdmin { project { branch = branch() } }
        withCeiling(AgentWriteMode.CONFIRM) {
            val account = writer(AgentWriteMode.CONFIRM)
            val client = client(account, "test-client/1.0")
            val names = toolNames(client)
            assertTrue("create_build" in names && "get_pending_action" in names, "$names")
            val result = client.callTool(
                "create_build",
                mapOf("project" to branch.project.name, "branch" to branch.name, "name" to "1.0"),
            )
            assertFalse(result.path("isError").asBoolean(false), "$result")
            val pending = result.path("content").path(0).path("text").asString().parseAsJson()
            assertEquals("pending", pending.path("status").asString())
            assertEquals("Create the build 1.0 on the branch ${branch.name} of ${branch.project.name}", pending.path("summary").asString())
            val id = pending.path("id").asString()
            assertTrue(pending.path("url").asString().endsWith("/extension/ai/agent-actions?id=$id"), "$pending")
            assertTrue(pending.path("expiresAt").asString().isNotBlank())
            val instructions = result.path("content").path(1).path("text").asString()
            assertTrue("get_pending_action" in instructions && "approve" in instructions, instructions)
            // Nothing created
            assertEquals(null, asAdmin { structureService.findBuildByName(branch.project.name, branch.name, "1.0").orElse(null) })
            val action = agentActionRepository.findByAccount(account.id()).single()
            assertEquals(AgentActionStatus.PENDING, action.status)
            // get_pending_action
            val status = client.callTool("get_pending_action", mapOf("id" to id))
            assertFalse(status.path("isError").asBoolean(false), "$status")
            val json = status.path("content").path(0).path("text").asString().parseAsJson()
            assertEquals("pending", json.path("status").asString())
        }
    }
}
