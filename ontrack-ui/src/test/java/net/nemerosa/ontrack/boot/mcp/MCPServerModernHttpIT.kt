package net.nemerosa.ontrack.boot.mcp

import io.modelcontextprotocol.json.McpJsonMapper
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper
import io.modelcontextprotocol.modern.McpException
import io.modelcontextprotocol.modern.McpSchema
import io.modelcontextprotocol.modern.client.McpClient
import io.modelcontextprotocol.modern.client.McpSyncClient
import io.modelcontextprotocol.modern.client.transport.HttpClientMcpTransport
import io.modelcontextprotocol.modern.client.transport.McpHttpRequestCustomizer
import net.nemerosa.ontrack.boot.Application
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.agent.AgentActionRepository
import net.nemerosa.ontrack.extension.ai.license.AILicensedFeatureProvider.Companion.FEATURE_AI
import net.nemerosa.ontrack.extension.license.DevLicenseService
import net.nemerosa.ontrack.extension.ai.agent.AgentActionService
import net.nemerosa.ontrack.extension.ai.agent.AgentActionStatus
import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteMode
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeService
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeSettings
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.extension.general.AgentsAdmittedProperty
import net.nemerosa.ontrack.extension.general.AgentsAdmittedPropertyType
import net.nemerosa.ontrack.it.AgentTestSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.TokensConstants
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The 2026-07-28 era of the MCP server over HTTP (#2306, ADR 0027), with the SDK's own 2026-07-28
 * client: discovery, the tools per write mode, the resource, and the approval in the client - a
 * write in `confirm` mode returns a form, and the retry with the answer decides the action.
 */
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "ontrack.config.extension.mcp.enabled=true",
    ],
)
class MCPServerModernHttpIT : AbstractMCPHttpIT() {

    @Autowired
    private lateinit var agentWriteModeService: AgentWriteModeService

    @Autowired
    private lateinit var agentActionRepository: AgentActionRepository

    @Autowired
    private lateinit var agentActionService: AgentActionService

    @Autowired
    private lateinit var agentTestSupport: AgentTestSupport

    @Autowired
    private lateinit var devLicenseService: DevLicenseService

    private val mapper: McpJsonMapper = JacksonMcpJsonMapper(JsonMapper.builder().build())

    private fun withCeiling(ceiling: AgentWriteMode, code: () -> Unit) {
        withSettings<AgentWriteModeSettings> {
            asAdmin { settingsManagerService.saveSettings(AgentWriteModeSettings(mcp = ceiling)) }
            code()
        }
    }

    /**
     * An account which may use the MCP server and has a write mode, with a global role
     */
    private fun writer(mode: AgentWriteMode, role: String = Roles.GLOBAL_AUTOMATION): Account {
        val account = asAdmin {
            doCreateAccount(doCreateAccountGroupWithGlobalRole(AIRoleContributor.AI_ASSISTANT_USER)).also {
                accountService.saveGlobalPermission(PermissionTargetType.ACCOUNT, it.id(), PermissionInput(role))
            }
        }
        asFixedAccount(account).call { agentWriteModeService.setWriteMode(AgentChannel.MCP, mode) }
        return account
    }

    /**
     * A 2026-07-28 client, with a token
     */
    private fun modern(token: String, name: String = "modern-test"): McpSyncClient {
        val transport = HttpClientMcpTransport.builder("http://localhost:$port/mcp")
            .jsonMapper(mapper)
            .requestCustomizer(McpHttpRequestCustomizer.fromSync { _, headers, _ ->
                headers.set(TokensConstants.HTTP_ONTRACK_TOKEN, token)
            })
            .build()
        return McpClient.sync(transport)
            .clientInfo(McpSchema.Implementation.builder(name, "2.0").build())
            .jsonMapper(mapper)
            .build()
    }

    private fun modern(account: Account): McpSyncClient = modern(token(account))

    private fun newBranch(): Branch {
        lateinit var branch: Branch
        asAdmin { project { branch = branch() } }
        return branch
    }

    private fun buildArgs(branch: Branch, name: String = "1.0"): Map<String, Any> =
        mapOf("project" to branch.project.name, "branch" to branch.name, "name" to name)

    private fun findBuild(branch: Branch, name: String = "1.0"): Build? =
        asAdmin { structureService.findBuildByName(branch.project.name, branch.name, name).orElse(null) }

    private fun McpSchema.CallToolResult.text(index: Int = 0): String =
        assertIs<McpSchema.TextContent>(content()[index]).text()

    private fun McpSchema.CallToolResult.json(): JsonNode = text().parseAsJson()

    /**
     * Calls a tool once, declaring form elicitation, and expects the approval form
     */
    private fun McpSyncClient.form(tool: String, arguments: Map<String, Any>): McpSchema.InputRequiredResult =
        assertIs<McpSchema.InputRequiredResult>(
            tool(tool).arguments(arguments).formElicitation { McpSchema.ElicitResult.cancel() }.callOnce()
        )

    /**
     * Retries a call with an answer to the approval form
     */
    private fun McpSyncClient.answer(
        tool: String,
        arguments: Map<String, Any>,
        state: String,
        action: String,
    ): McpSchema.CallToolResult =
        assertIs<McpSchema.CallToolResult>(
            tool(tool)
                .arguments(arguments)
                .inputResponses(mapOf("approval" to mapOf("action" to action, "content" to emptyMap<String, Any>())))
                .requestState(state)
                .formElicitation { McpSchema.ElicitResult.cancel() }
                .callOnce()
        )

    private fun McpSchema.InputRequiredResult.form(): McpSchema.ElicitFormRequest {
        val request = assertIs<McpSchema.ElicitInputRequest>(inputRequests()?.get("approval"))
        return assertIs<McpSchema.ElicitFormRequest>(request.params())
    }

    // Discovery and parity

    @Test
    fun `server discover lists 2026-07-28, the instructions and the capabilities`() {
        val result = modern(account()).discover()
        assertEquals(listOf("2026-07-28"), result.supportedVersions())
        assertTrue(result.instructions()!!.contains("yontrack://schema"))
        assertNotNull(result.capabilities().tools())
        assertNotNull(result.capabilities().resources())
    }

    @Test
    fun `The tools are those of 2025, the write tools only when the mode allows writes`() {
        withCeiling(AgentWriteMode.AUTO) {
            val readOnly = modern(account(role = Roles.GLOBAL_AUTOMATION)).listTools().list().tools()
                .associateBy { it.name() }
            assertTrue("list_projects" in readOnly && "get_pending_action" in readOnly, "${readOnly.keys}")
            assertFalse("create_build" in readOnly)
            assertEquals(true, readOnly.getValue("list_projects").annotations()?.readOnlyHint())
            val writes = modern(writer(AgentWriteMode.AUTO)).listTools().skipCache().list().tools()
                .associateBy { it.name() }
            listOf(
                "create_project", "create_branch", "create_build", "create_validation_stamp",
                "create_validation_run", "create_promotion_level", "promote_build", "set_build_links",
            ).forEach { name ->
                val tool = assertNotNull(writes[name], "Write tool $name listed")
                assertEquals(false, tool.annotations()?.readOnlyHint(), name)
                assertEquals(false, tool.annotations()?.destructiveHint(), name)
            }
            // Same set as on 2025
            val legacy = MCPHttpClient.token(port, token(writer(AgentWriteMode.AUTO))).listTools().values()
                .map { it.path("name").asString() }.toSet()
            assertEquals(legacy, writes.keys)
        }
    }

    @Test
    fun `A read tool and the schema resource`() {
        val project = asAdmin { project() }
        val client = modern(account())
        val result = client.tool("list_projects").arguments(emptyMap()).call()
        assertNotEquals(true, result.isError())
        assertTrue(result.json().any { it.path("name").asString() == project.name }, result.text())
        val schema = client.resource("yontrack://schema").read()
        val contents = assertIs<McpSchema.TextResourceContents>(schema.contents().single())
        assertTrue(contents.text().contains("type Query"))
    }

    @Test
    fun `In auto mode, a write runs at once and records the client of the request`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.AUTO) {
            val account = writer(AgentWriteMode.AUTO)
            val result = modern(account).tool("create_build").arguments(buildArgs(branch)).call()
            assertNotEquals(true, result.isError(), result.text())
            assertNotNull(findBuild(branch))
            val action = agentActionRepository.findByAccount(account.id()).single()
            assertEquals(AgentActionStatus.EXECUTED, action.status)
            assertEquals("modern-test/2.0", action.clientName)
        }
    }

    // Approval in the client

    @Test
    fun `Accept - the action is executed and its result returned in the same call`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.CONFIRM) {
            val account = writer(AgentWriteMode.CONFIRM)
            var asked: McpSchema.ElicitFormRequest? = null
            val result = modern(account).tool("create_build")
                .arguments(buildArgs(branch))
                .formElicitation { form ->
                    asked = form
                    McpSchema.ElicitResult.accept(emptyMap())
                }
                .call()
            assertNotEquals(true, result.isError(), result.text())
            val json = result.json()
            assertEquals("executed", json.path("status").asString())
            assertEquals("1.0", json.path("result").path("name").asString())
            assertNotNull(findBuild(branch))
            // The form
            val form = assertNotNull(asked)
            val action = agentActionRepository.findByAccount(account.id()).single()
            assertTrue(form.message().contains(action.summary), form.message())
            assertTrue(form.message().contains("create_build"), form.message())
            assertTrue(form.message().contains("/extension/ai/agent-actions?id=${action.id}"), form.message())
            assertTrue(form.message().contains("Expires at"), form.message())
            assertEquals(emptyMap<String, Any>(), form.requestedSchema()["properties"])
            // The action
            assertEquals(AgentActionStatus.EXECUTED, action.status)
            assertEquals(account.id(), action.decidedBy)
            assertEquals("modern-test/2.0", action.clientName)
        }
    }

    @Test
    fun `Accept on a failing run - the action failed, its error returned`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.CONFIRM) {
            // May not create a build
            val account = writer(AgentWriteMode.CONFIRM, role = Roles.GLOBAL_READ_ONLY)
            val result = modern(account).tool("create_build")
                .arguments(buildArgs(branch))
                .formElicitation { McpSchema.ElicitResult.accept(emptyMap()) }
                .call()
            assertEquals(true, result.isError())
            val json = result.json()
            assertEquals("failed", json.path("status").asString())
            assertTrue(json.path("error").asString().isNotBlank())
            assertNull(findBuild(branch))
            assertEquals(AgentActionStatus.FAILED, agentActionRepository.findByAccount(account.id()).single().status)
        }
    }

    @Test
    fun `Decline - the action is rejected and never runs`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.CONFIRM) {
            val account = writer(AgentWriteMode.CONFIRM)
            val result = modern(account).tool("create_build")
                .arguments(buildArgs(branch))
                .formElicitation { McpSchema.ElicitResult.decline() }
                .call()
            assertEquals("rejected", result.json().path("status").asString())
            assertNull(findBuild(branch))
            assertEquals(AgentActionStatus.REJECTED, agentActionRepository.findByAccount(account.id()).single().status)
        }
    }

    @Test
    fun `Cancel - the action stays pending, and is approved on the page`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.CONFIRM) {
            val account = writer(AgentWriteMode.CONFIRM)
            val result = modern(account).tool("create_build")
                .arguments(buildArgs(branch))
                .formElicitation { McpSchema.ElicitResult.cancel() }
                .call()
            val pending = result.json()
            assertEquals("pending", pending.path("status").asString())
            assertTrue("get_pending_action" in result.text(1))
            val id = pending.path("id").asString()
            assertEquals(AgentActionStatus.PENDING, agentActionRepository.findById(id)?.status)
            assertNull(findBuild(branch))
            // On the page
            asFixedAccount(account).call { agentActionService.approve(id) }
            assertNotNull(findBuild(branch))
        }
    }

    @Test
    fun `A replayed retry gives the status of the action, which never runs twice`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.CONFIRM) {
            val account = writer(AgentWriteMode.CONFIRM)
            val client = modern(account)
            val args = buildArgs(branch)
            val state = assertNotNull(client.form("create_build", args).requestState())
            assertEquals("executed", client.answer("create_build", args, state, "accept").json().path("status").asString())
            // Replayed
            val replayed = client.answer("create_build", args, state, "accept")
            assertNotEquals(true, replayed.isError())
            assertEquals("executed", replayed.json().path("status").asString())
            val replayedDecline = client.answer("create_build", args, state, "decline")
            assertEquals("executed", replayedDecline.json().path("status").asString())
            val action = agentActionRepository.findByAccount(account.id()).single()
            assertEquals(AgentActionStatus.EXECUTED, action.status)
            assertNotNull(findBuild(branch))
        }
    }

    @Test
    fun `A retry by another account is refused`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.CONFIRM) {
            val account = writer(AgentWriteMode.CONFIRM)
            val args = buildArgs(branch)
            val state = assertNotNull(modern(account).form("create_build", args).requestState())
            val other = modern(writer(AgentWriteMode.CONFIRM))
            assertThrows<McpException> { other.answer("create_build", args, state, "accept") }
            assertEquals(AgentActionStatus.PENDING, agentActionRepository.findByAccount(account.id()).single().status)
            assertNull(findBuild(branch))
        }
    }

    @Test
    fun `A retry with other arguments, or a tampered state, is refused`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.CONFIRM) {
            val account = writer(AgentWriteMode.CONFIRM)
            val client = modern(account)
            val args = buildArgs(branch)
            val state = assertNotNull(client.form("create_build", args).requestState())
            val other = client.answer("create_build", buildArgs(branch, "2.0"), state, "accept")
            assertEquals(true, other.isError())
            assertThrows<McpException> { client.answer("create_build", args, state.dropLast(3) + "abc", "accept") }
            assertEquals(AgentActionStatus.PENDING, agentActionRepository.findByAccount(account.id()).single().status)
            assertNull(findBuild(branch))
            assertNull(findBuild(branch, "2.0"))
        }
    }

    @Test
    fun `An expired action gives its status, and does not run`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.CONFIRM) {
            val account = writer(AgentWriteMode.CONFIRM)
            val client = modern(account)
            val args = buildArgs(branch)
            val state = assertNotNull(client.form("create_build", args).requestState())
            val action = agentActionRepository.findByAccount(account.id()).single()
            assertTrue(agentActionRepository.expire(action.id, Time.now().plusMinutes(30)))
            val result = client.answer("create_build", args, state, "accept")
            assertEquals("expired", result.json().path("status").asString())
            assertNull(findBuild(branch))
        }
    }

    @Test
    fun `Without form elicitation, the pending response`() {
        val branch = newBranch()
        withCeiling(AgentWriteMode.CONFIRM) {
            val account = writer(AgentWriteMode.CONFIRM)
            val result = assertIs<McpSchema.CallToolResult>(
                modern(account).tool("create_build").arguments(buildArgs(branch)).callOnce()
            )
            assertEquals("pending", result.json().path("status").asString())
            assertTrue("get_pending_action" in result.text(1))
            assertEquals(AgentActionStatus.PENDING, agentActionRepository.findByAccount(account.id()).single().status)
        }
    }

    @Test
    fun `An agent account gets the pending response, its owner approving in Yontrack`() {
        lateinit var build: Build
        asAdmin {
            project {
                branch {
                    val pl = promotionLevel("GOLD")
                    setProperty(pl, AgentsAdmittedPropertyType::class.java, AgentsAdmittedProperty())
                    build = build("1.0")
                }
            }
        }
        withCeiling(AgentWriteMode.CONFIRM) {
            val owner = writer(AgentWriteMode.CONFIRM)
            val agent = agentTestSupport.registerAgent(owner)
            asFixedAccount(owner).call {
                agentWriteModeService.setWriteMode(AgentChannel.MCP, AgentWriteMode.CONFIRM, agentId = agent.account.id())
            }
            val result = assertIs<McpSchema.CallToolResult>(
                modern(agent.token).tool("promote_build")
                    .arguments(
                        mapOf(
                            "project" to build.project.name, "branch" to build.branch.name,
                            "build" to "1.0", "promotion" to "GOLD",
                        )
                    )
                    .formElicitation { McpSchema.ElicitResult.accept(emptyMap()) }
                    .callOnce()
            )
            assertEquals("pending", result.json().path("status").asString(), result.text())
            assertEquals(AgentActionStatus.PENDING, agentActionRepository.findByAccount(agent.account.id()).single().status)
        }
    }

    // Routing

    /**
     * A raw 2026-07-28 request
     */
    private fun post(token: String, method: String, version: String = "2026-07-28"): HttpResponse<String> {
        val body = mapOf(
            "jsonrpc" to "2.0",
            "id" to 1,
            "method" to method,
            "params" to mapOf(
                "_meta" to mapOf(
                    McpSchema.MetaKeys.PROTOCOL_VERSION to version,
                    McpSchema.MetaKeys.CLIENT_CAPABILITIES to emptyMap<String, Any>(),
                ),
            ),
        ).asJson().toString()
        return HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI("$baseUrl/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("Mcp-Method", method)
                .header("MCP-Protocol-Version", version)
                .header(TokensConstants.HTTP_ONTRACK_TOKEN, token)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
    }

    @Test
    fun `An unsupported version gets -32022 with the supported versions`() {
        val response = post(token(account()), "tools/list", version = "2099-01-01")
        val json = response.body().parseAsJson()
        assertEquals(-32022, json.path("error").path("code").asInt(), response.body())
        assertEquals(listOf("2026-07-28"), json.path("error").path("data").path("supported").values().map { it.asString() })
    }

    @Test
    fun `The checks of the licence and of McpUse stand in front of the 2026-07-28 era too`() {
        assertEquals(200, post(token(account()), "server/discover").statusCode())
        assertEquals(403, post(token(account(mcp = false)), "server/discover").statusCode())
        devLicenseService.setFeatureEnabled(FEATURE_AI, false)
        try {
            assertEquals(404, post(token(account()), "server/discover").statusCode())
        } finally {
            devLicenseService.setFeatureEnabled(FEATURE_AI, true)
        }
    }

    private fun assertNotEquals(unexpected: Any?, actual: Any?, message: String? = null) =
        kotlin.test.assertNotEquals(unexpected, actual, message)
}
