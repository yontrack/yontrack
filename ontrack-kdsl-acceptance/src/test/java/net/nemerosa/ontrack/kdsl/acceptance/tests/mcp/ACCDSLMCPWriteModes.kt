package net.nemerosa.ontrack.kdsl.acceptance.tests.mcp

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.kdsl.acceptance.tests.ACCProperties
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.email
import net.nemerosa.ontrack.kdsl.spec.admin.admin
import net.nemerosa.ontrack.kdsl.spec.settings.SettingsInterface
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The write modes of the MCP server (#2304), as an MCP client sees them over HTTP: no write tool in
 * `read-only`, the write tools in `auto`, `create_build` creating the build, and the ceiling lowered
 * hiding them on the next request.
 *
 * The acceptance tests do not depend on the extension: the IDs of the settings and of the roles are
 * spelled out here.
 */
class ACCDSLMCPWriteModes : AbstractACCDSLTestSupport() {

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class AgentWriteModeSettings(
        val mcp: String = "READ_ONLY",
        // Kept as it is by the tests of the MCP server (#2311)
        val chat: String = "READ_ONLY",
    )

    private val ceiling: SettingsInterface<AgentWriteModeSettings>
        get() = SettingsInterface(
            connector = ontrack.connector,
            id = "agent-write-modes",
            type = AgentWriteModeSettings::class,
        )

    private val http: HttpClient = HttpClient.newHttpClient()

    private val url: String get() = ACCProperties.Connection.url.trimEnd('/')

    private val ids = AtomicInteger()

    private fun mcp(token: String, method: String, params: Map<String, Any?> = emptyMap()): JsonNode {
        val body = mapOf("jsonrpc" to "2.0", "id" to ids.incrementAndGet(), "method" to method, "params" to params)
            .asJson().toString()
        val response = http.send(
            HttpRequest.newBuilder(URI("$url/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("MCP-Protocol-Version", ACCDSLMCPServer.PROTOCOL_VERSION)
                .header("X-Ontrack-Token", token)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, response.statusCode(), "$method: ${response.body()}")
        val text = response.body().trim()
        val json = if (text.startsWith("{")) text.parseAsJson() else
            text.lines().first { it.startsWith("data:") }.removePrefix("data:").trim().parseAsJson()
        return json.path("result")
    }

    private fun tools(token: String): List<String> =
        mcp(token, "tools/list").path("tools").values().map { it.path("name").asString() }

    private fun graphql(token: String, query: String, variables: Map<String, Any?>): JsonNode {
        val response = http.send(
            HttpRequest.newBuilder(URI("$url/graphql"))
                .header("Content-Type", "application/json")
                .header("X-Ontrack-Token", token)
                .POST(HttpRequest.BodyPublishers.ofString(mapOf("query" to query, "variables" to variables).asJson().toString()))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, response.statusCode(), response.body())
        return response.body().parseAsJson()
    }

    /**
     * A user allowed to use the MCP server and to create builds, in the given mode, and its token
     */
    private fun writer(mode: String): String {
        val account = ontrack.admin.createUser(email = email())
        ontrack.admin.grantGlobalRoleToAccount(account, ACCDSLMCPServer.AI_ASSISTANT_USER)
        ontrack.admin.grantGlobalRoleToAccount(account, AUTOMATION)
        val token = ACCProperties.getOrCreateToken(username = account.email)
        val result = graphql(
            token,
            """
                mutation(${'$'}mode: AgentWriteMode!) {
                    setAgentWriteMode(input: { channel: MCP, mode: ${'$'}mode }) {
                        errors { message }
                        writeMode { mode effectiveMode }
                    }
                }
            """.trimIndent(),
            mapOf("mode" to mode),
        )
        val payload = result.path("data").path("setAgentWriteMode")
        assertEquals(0, payload.path("errors").size(), result.toString())
        assertEquals(mode, payload.path("writeMode").path("mode").asString())
        return token
    }

    @Test
    fun `In read-only, no write tool, in auto the write tools and create_build creating the build, and lowering the ceiling hides them`() {
        ceiling.with({ it.copy(mcp = "AUTO") }) {
            // Read-only, the default
            val readOnly = writer("READ_ONLY")
            val readOnlyTools = tools(readOnly)
            assertTrue("list_projects" in readOnlyTools)
            assertFalse("create_build" in readOnlyTools, "No write tool in read-only: $readOnlyTools")
            // Auto
            val auto = writer("AUTO")
            val autoTools = tools(auto)
            assertTrue("create_build" in autoTools && "promote_build" in autoTools, "Write tools in auto: $autoTools")
            project {
                branch {
                    val result = mcp(
                        auto, "tools/call",
                        mapOf("name" to "create_build", "arguments" to mapOf("project" to project.name, "branch" to name, "name" to "1.0")),
                    )
                    assertFalse(result.path("isError").asBoolean(false), result.toString())
                    val build = result.path("content").path(0).path("text").asString().parseAsJson()
                    assertEquals("1.0", build.path("name").asString())
                    assertEquals("1.0", ontrack.findBuildByName(project.name, name, "1.0")?.name, "The build is created")
                }
            }
            // Lowering the ceiling: hidden on the next request
            ceiling.set(AgentWriteModeSettings(mcp = "READ_ONLY"))
            assertFalse("create_build" in tools(auto), "Hidden once the ceiling is lowered")
            val refused = mcp(auto, "tools/call", mapOf("name" to "create_project", "arguments" to mapOf("name" to "p")))
            assertTrue(refused.path("isError").asBoolean(), refused.toString())
            assertTrue(
                "mode: read-only" in refused.path("content").path(0).path("text").asString(),
                refused.toString(),
            )
        }
    }

    companion object {
        /** `Roles.GLOBAL_AUTOMATION` */
        const val AUTOMATION = "AUTOMATION"
    }
}
