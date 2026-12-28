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
import kotlin.test.assertTrue

/**
 * The approval in the client (#2306), as a 2026-07-28 MCP client sees it over HTTP: in `confirm`,
 * `promote_build` returns a form, the client retries the call with the user's acceptance and the
 * signed request state, and the action is executed in that call - the promotion exists.
 *
 * The client speaks the protocol itself - its `_meta`, its `Mcp-*` headers, its multi round-trip
 * request - so that the acceptance tests do not depend on the MCP SDK.
 */
class ACCDSLMCPApprovalInClient : AbstractACCDSLTestSupport() {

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

    /**
     * A `tools/call` on the 2026-07-28 protocol, declaring form elicitation
     */
    private fun call(token: String, name: String, params: Map<String, Any?>): JsonNode {
        val body = mapOf(
            "jsonrpc" to "2.0",
            "id" to ids.incrementAndGet(),
            "method" to "tools/call",
            "params" to params + mapOf(
                "name" to name,
                "_meta" to mapOf(
                    "io.modelcontextprotocol/protocolVersion" to PROTOCOL_VERSION,
                    "io.modelcontextprotocol/clientCapabilities" to mapOf("elicitation" to mapOf("form" to emptyMap<String, Any>())),
                    "io.modelcontextprotocol/clientInfo" to mapOf("name" to "acceptance-client", "version" to "2.0"),
                ),
            ),
        ).asJson().toString()
        val response = http.send(
            HttpRequest.newBuilder(URI("$url/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("MCP-Protocol-Version", PROTOCOL_VERSION)
                .header("Mcp-Method", "tools/call")
                .header("Mcp-Name", name)
                .header("X-Ontrack-Token", token)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, response.statusCode(), response.body())
        val text = response.body().trim()
        val json = if (text.startsWith("{")) text.parseAsJson() else
            text.lines().first { it.startsWith("data:") }.removePrefix("data:").trim().parseAsJson()
        return json.path("result")
    }

    private fun graphql(token: String, query: String): JsonNode {
        val response = http.send(
            HttpRequest.newBuilder(URI("$url/graphql"))
                .header("Content-Type", "application/json")
                .header("X-Ontrack-Token", token)
                .POST(HttpRequest.BodyPublishers.ofString(mapOf("query" to query).asJson().toString()))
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
        val payload = graphql(
            token,
            """
                mutation {
                    setAgentWriteMode(input: { channel: MCP, mode: CONFIRM }) {
                        errors { message }
                        writeMode { effectiveMode }
                    }
                }
            """.trimIndent(),
        ).path("data").path("setAgentWriteMode")
        assertEquals(0, payload.path("errors").size(), payload.toString())
        assertEquals("CONFIRM", payload.path("writeMode").path("effectiveMode").asString())
        return token
    }

    @Test
    fun `In confirm, promote_build asks for the approval in the client, and is executed on acceptance`() {
        ceiling.with({ it.copy(mcp = "CONFIRM") }) {
            val token = writer()
            project {
                branch {
                    promotion("GOLD")
                    build("1.0") {
                        val arguments = mapOf(
                            "project" to branch.project.name,
                            "branch" to branch.name,
                            "build" to "1.0",
                            "promotion" to "GOLD",
                        )
                        // The form
                        val form = call(token, "promote_build", mapOf("arguments" to arguments))
                        assertEquals("input_required", form.path("resultType").asString(), form.toString())
                        val state = form.path("requestState").asString()
                        assertTrue(state.isNotBlank(), form.toString())
                        val elicitation = form.path("inputRequests").path("approval")
                        assertEquals("elicitation/create", elicitation.path("method").asString(), form.toString())
                        assertTrue("promote_build" in elicitation.path("params").path("message").asString(), form.toString())
                        assertTrue(getPromotionRunsForPromotionLevel("GOLD").isEmpty(), "Not promoted yet")
                        // Accepting
                        val result = call(
                            token,
                            "promote_build",
                            mapOf(
                                "arguments" to arguments,
                                "inputResponses" to mapOf(
                                    "approval" to mapOf("action" to "accept", "content" to emptyMap<String, Any>()),
                                ),
                                "requestState" to state,
                            ),
                        )
                        val status = result.path("content").path(0).path("text").asString().parseAsJson()
                        assertEquals("executed", status.path("status").asString(), result.toString())
                        assertEquals("GOLD", status.path("result").path("promotionLevel").path("name").asString(), status.toString())
                        assertEquals(1, getPromotionRunsForPromotionLevel("GOLD").size, "Promoted")
                    }
                }
            }
        }
    }

    companion object {
        const val PROTOCOL_VERSION = "2026-07-28"
    }
}
