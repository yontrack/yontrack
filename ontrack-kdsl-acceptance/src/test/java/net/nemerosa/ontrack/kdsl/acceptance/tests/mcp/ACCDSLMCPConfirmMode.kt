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
 * The confirm mode of the MCP server (#2305), as an MCP client and its user see it over HTTP:
 * `promote_build` returns a pending action and promotes nothing, the user approves it through
 * GraphQL, then `get_pending_action` says it was executed, and the promotion exists.
 *
 * The acceptance tests do not depend on the extension: the IDs of the settings and of the roles are
 * spelled out here.
 */
class ACCDSLMCPConfirmMode : AbstractACCDSLTestSupport() {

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
                .header("User-Agent", "acceptance-client/1.0")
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

    private fun tool(token: String, name: String, arguments: Map<String, Any?>): JsonNode {
        val result = mcp(token, "tools/call", mapOf("name" to name, "arguments" to arguments))
        assertFalse(result.path("isError").asBoolean(false), result.toString())
        return result
    }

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
     * A user allowed to use the MCP server and to promote, in the confirm mode, and its token
     */
    private fun writer(): String {
        val account = ontrack.admin.createUser(email = email())
        ontrack.admin.grantGlobalRoleToAccount(account, ACCDSLMCPServer.AI_ASSISTANT_USER)
        ontrack.admin.grantGlobalRoleToAccount(account, ACCDSLMCPWriteModes.AUTOMATION)
        val token = ACCProperties.getOrCreateToken(username = account.email)
        val result = graphql(
            token,
            """
                mutation {
                    setAgentWriteMode(input: { channel: MCP, mode: CONFIRM }) {
                        errors { message }
                        writeMode { mode effectiveMode }
                    }
                }
            """.trimIndent(),
            emptyMap(),
        )
        val payload = result.path("data").path("setAgentWriteMode")
        assertEquals(0, payload.path("errors").size(), result.toString())
        assertEquals("CONFIRM", payload.path("writeMode").path("effectiveMode").asString())
        return token
    }

    @Test
    fun `In confirm, promote_build is pending, approved through GraphQL, then executed`() {
        ceiling.with({ it.copy(mcp = "CONFIRM") }) {
            val token = writer()
            project {
                branch {
                    promotion("GOLD")
                    build("1.0") {
                        // Asking
                        val result = tool(
                            token, "promote_build",
                            mapOf("project" to branch.project.name, "branch" to branch.name, "build" to "1.0", "promotion" to "GOLD"),
                        )
                        val pending = result.path("content").path(0).path("text").asString().parseAsJson()
                        assertEquals("pending", pending.path("status").asString())
                        val id = pending.path("id").asString()
                        assertTrue(pending.path("url").asString().endsWith("/extension/ai/agent-actions?id=$id"), "$pending")
                        assertTrue(
                            "get_pending_action" in result.path("content").path(1).path("text").asString(),
                            result.toString(),
                        )
                        assertTrue(getPromotionRunsForPromotionLevel("GOLD").isEmpty(), "Not promoted yet")
                        // Still pending
                        val before = tool(token, "get_pending_action", mapOf("id" to id))
                            .path("content").path(0).path("text").asString().parseAsJson()
                        assertEquals("pending", before.path("status").asString())
                        // Pending for its user, and counted
                        val listed = graphql(
                            token,
                            "{ pendingAgentActions { id tool clientName } agentActionsSummary { available pendingCount } }",
                            emptyMap(),
                        ).path("data")
                        assertEquals(id, listed.path("pendingAgentActions").path(0).path("id").asString(), listed.toString())
                        assertEquals("promote_build", listed.path("pendingAgentActions").path(0).path("tool").asString())
                        assertEquals("acceptance-client/1.0", listed.path("pendingAgentActions").path(0).path("clientName").asString())
                        assertTrue(listed.path("agentActionsSummary").path("available").asBoolean())
                        assertEquals(1, listed.path("agentActionsSummary").path("pendingCount").asInt())
                        // Approving
                        val approval = graphql(
                            token,
                            """
                                mutation(${'$'}id: String!) {
                                    approveAgentAction(input: { id: ${'$'}id }) {
                                        errors { message }
                                        action { status error }
                                    }
                                }
                            """.trimIndent(),
                            mapOf("id" to id),
                        ).path("data").path("approveAgentAction")
                        assertEquals(0, approval.path("errors").size(), approval.toString())
                        assertEquals("EXECUTED", approval.path("action").path("status").asString(), approval.toString())
                        // Executed
                        val after = tool(token, "get_pending_action", mapOf("id" to id))
                            .path("content").path(0).path("text").asString().parseAsJson()
                        assertEquals("executed", after.path("status").asString(), after.toString())
                        assertEquals("GOLD", after.path("result").path("promotionLevel").path("name").asString(), after.toString())
                        assertEquals(1, getPromotionRunsForPromotionLevel("GOLD").size, "Promoted")
                    }
                }
            }
        }
    }
}
