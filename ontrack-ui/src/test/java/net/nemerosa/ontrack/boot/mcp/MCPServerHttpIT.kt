package net.nemerosa.ontrack.boot.mcp

import net.nemerosa.ontrack.boot.Application
import net.nemerosa.ontrack.extension.ai.license.AILicensedFeatureProvider.Companion.FEATURE_AI
import net.nemerosa.ontrack.extension.license.DevLicenseService
import net.nemerosa.ontrack.it.AgentTestSupport
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.Roles
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The MCP server enabled (#2303): the transport, the tools and the resource, the permission, the
 * licence, and the OAuth discovery metadata.
 */
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "ontrack.config.extension.mcp.enabled=true",
    ],
)
class MCPServerHttpIT : AbstractMCPHttpIT() {

    @Autowired
    private lateinit var devLicenseService: DevLicenseService

    @Autowired
    private lateinit var agentTestSupport: AgentTestSupport

    @Value("\${spring.security.oauth2.resourceserver.jwt.issuer-uri:}")
    private lateinit var issuerUri: String

    private fun <T> withoutAILicence(code: () -> T): T {
        devLicenseService.setFeatureEnabled(FEATURE_AI, false)
        return try {
            code()
        } finally {
            devLicenseService.setFeatureEnabled(FEATURE_AI, true)
        }
    }

    // Transport

    @Test
    fun `Initialize gives the server, its instructions and its capabilities`() {
        val result = client().initialize()
        assertEquals("yontrack", result.path("serverInfo").path("name").asString())
        assertTrue(result.path("instructions").asString().contains("graphql_query"))
        assertTrue(result.path("instructions").asString().contains("yontrack://schema"))
        assertTrue(result.path("capabilities").has("tools"))
        assertTrue(result.path("capabilities").has("resources"))
    }

    @Test
    fun `The tools of the sidecar, all read-only`() {
        val tools = client().listTools()
        val names = tools.values().map { it.path("name").asString() }
        assertEquals(
            listOf(
                "list_projects", "list_branches", "list_builds", "find_build", "get_build_duration",
                "list_validation_stamps", "get_validation_runs", "list_promotion_levels",
                "get_promotion_level_image", "get_promotion_runs", "get_build_links",
                "search", "search_commits", "search_issues",
                "build_readiness", "changes_since_deployed", "deployments", "dependency_builds_at_level",
                "agent_policy", "graphql_query", "get_pending_action",
                // The documentation of this version (#2313)
                "search_docs", "read_doc",
            ).sorted(),
            names.sorted(),
        )
        tools.values().forEach { tool ->
            assertTrue(tool.path("annotations").path("readOnlyHint").asBoolean(), "${tool.path("name")} is read-only")
            assertEquals("object", tool.path("inputSchema").path("type").asString())
        }
    }

    @Test
    fun `Calling a tool returns its JSON as text`() {
        val project = asAdmin { project() }
        val result = client().callTool("list_projects", mapOf("name" to project.name))
        assertFalse(result.path("isError").asBoolean(false))
        val text = result.path("content").path(0)
        assertEquals("text", text.path("type").asString())
        val projects = text.path("text").asString().parseAsJson()
        assertEquals(project.name, projects.path(0).path("name").asString())
    }

    @Test
    fun `A failed tool call is an error result`() {
        val result = client().callTool("build_readiness", mapOf("project" to "p", "branch" to "b", "build" to "1"))
        assertTrue(result.path("isError").asBoolean())
        assertEquals(
            "Exactly one of 'promotionLevel' or 'environment' must be given",
            result.path("content").path(0).path("text").asString(),
        )
    }

    @Test
    fun `A mutation through graphql_query is refused`() {
        val project = asAdmin { project() }
        val result = client(account(Roles.GLOBAL_ADMINISTRATOR)).callTool(
            "graphql_query",
            mapOf("query" to "# comment\n mutation { disableProject(input: {id: ${project.id()}}) { errors { message } } }"),
        )
        assertTrue(result.path("isError").asBoolean())
        assertFalse(asAdmin { structureService.getProject(project.id).isDisabled })
    }

    @Test
    fun `The GraphQL schema is a resource`() {
        val mcp = client()
        val resources = mcp.call("resources/list").path("resources")
        assertEquals("yontrack://schema", resources.path(0).path("uri").asString())
        val contents = mcp.call("resources/read", mapOf("uri" to "yontrack://schema")).path("contents").path(0)
        assertTrue(contents.path("text").asString().contains("type Query"))
    }

    // Permission

    @Test
    fun `Forbidden without McpUse`() {
        val mcp = MCPHttpClient.token(port, token(account(mcp = false)))
        assertEquals(403, mcp.post("tools/list").statusCode())
    }

    @Test
    fun `Allowed to an administrator`() {
        assertEquals(200, client(account(Roles.GLOBAL_ADMINISTRATOR, mcp = false)).post("tools/list").statusCode())
    }

    @Test
    fun `Allowed to a read-only token`() {
        val project = asAdmin { project() }
        val mcp = MCPHttpClient.token(port, token(account(), readOnly = true))
        val result = mcp.callTool("list_projects", mapOf("name" to project.name))
        assertEquals(project.name, result.path("content").path(0).path("text").asString().parseAsJson().path(0).path("name").asString())
    }

    @Test
    fun `Allowed to an agent whose owner has McpUse, with its session headers`() {
        val agent = agentTestSupport.registerAgent(owner = account())
        val mcp = MCPHttpClient.token(port, agent.token, sessionId = "s-1", sessionLink = "https://claude.ai/code/s-1")
        val result = mcp.callTool("graphql_query", mapOf("query" to "{ user { account { email } } }"))
        assertFalse(result.path("isError").asBoolean(false), result.toString())
        assertEquals(
            agent.account.email,
            result.path("content").path(0).path("text").asString().parseAsJson().path("user").path("account").path("email").asString(),
        )
    }

    @Test
    fun `Refused to an agent whose owner has not McpUse`() {
        val agent = agentTestSupport.registerAgent(owner = account(mcp = false))
        assertEquals(403, MCPHttpClient.token(port, agent.token).post("tools/list").statusCode())
    }

    // Authentication and discovery

    @Test
    fun `Without authentication, a 401 pointing at the metadata`() {
        val response = MCPHttpClient.anonymous(port).post("tools/list")
        assertEquals(401, response.statusCode())
        val header = response.headers().firstValue("WWW-Authenticate").orElse("")
        assertTrue(header.startsWith("Bearer"), header)
        assertTrue(header.contains("""resource_metadata="$baseUrl/.well-known/oauth-protected-resource/mcp""""), header)
    }

    @Test
    fun `A 401 elsewhere does not point at the metadata`() {
        val header = get("/rest/structure/projects").headers().firstValue("WWW-Authenticate").orElse("")
        assertFalse(header.contains("resource_metadata"), header)
    }

    @Test
    fun `The discovery metadata gives the MCP server and the issuer`() {
        listOf(
            "/.well-known/oauth-protected-resource",
            "/.well-known/oauth-protected-resource/mcp",
        ).forEach { path ->
            val response = get(path)
            assertEquals(200, response.statusCode(), path)
            val metadata = response.body().parseAsJson()
            assertEquals("$baseUrl/mcp", metadata.path("resource").asString(), path)
            if (issuerUri.isNotBlank()) {
                assertEquals(listOf(issuerUri), metadata.path("authorization_servers").values().map { it.asString() }, path)
            }
        }
        assertEquals(404, get("/.well-known/oauth-protected-resource/other").statusCode())
    }

    // Licence

    @Test
    fun `Without the licence, the server and its metadata are not found`() {
        val mcp = client()
        withoutAILicence {
            assertEquals(404, mcp.post("tools/list").statusCode())
            assertEquals(404, get("/.well-known/oauth-protected-resource").statusCode())
            assertEquals(404, get("/.well-known/oauth-protected-resource/mcp").statusCode())
            val header = MCPHttpClient.anonymous(port).post("tools/list").headers().firstValue("WWW-Authenticate").orElse("")
            assertFalse(header.contains("resource_metadata"), header)
        }
    }
}
