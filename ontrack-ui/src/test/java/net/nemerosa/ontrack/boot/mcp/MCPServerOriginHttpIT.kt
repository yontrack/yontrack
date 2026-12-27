package net.nemerosa.ontrack.boot.mcp

import io.modelcontextprotocol.modern.McpSchema
import net.nemerosa.ontrack.boot.Application
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.structure.TokensConstants
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val UI_URL = "https://yontrack.example.com"
private const val EXTRA_ORIGIN = "http://localhost:6274"
private const val MODERN = "2026-07-28"

/**
 * The `Origin` check of the MCP server (#2306), against DNS rebinding, on both protocol eras: no
 * `Origin` is accepted, as are the UI URL and the configured origins; any other origin is
 * forbidden (`403`).
 */
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "ontrack.config.extension.mcp.enabled=true",
        "ontrack.config.url=$UI_URL/",
        "ontrack.config.extension.mcp.allowed-origins[0]=$EXTRA_ORIGIN",
    ],
)
class MCPServerOriginHttpIT : AbstractMCPHttpIT() {

    private val http: HttpClient = HttpClient.newHttpClient()

    /**
     * A raw request to `/mcp`, with an optional `Origin`
     */
    private fun post(
        origin: String?,
        method: String,
        params: Map<String, Any?> = emptyMap(),
        modern: Boolean,
        token: String = token(account()),
    ): HttpResponse<String> {
        val body = mapOf(
            "jsonrpc" to "2.0",
            "id" to 1,
            "method" to method,
            "params" to if (modern) {
                params + mapOf(
                    "_meta" to mapOf(
                        McpSchema.MetaKeys.PROTOCOL_VERSION to MODERN,
                        McpSchema.MetaKeys.CLIENT_CAPABILITIES to emptyMap<String, Any>(),
                    ),
                )
            } else {
                params
            },
        ).asJson().toString()
        val builder = HttpRequest.newBuilder(URI("$baseUrl/mcp"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .header(TokensConstants.HTTP_ONTRACK_TOKEN, token)
            .POST(HttpRequest.BodyPublishers.ofString(body))
        if (modern) {
            builder.header("Mcp-Method", method)
            builder.header("MCP-Protocol-Version", MODERN)
            (params["name"] as? String)?.let { builder.header("Mcp-Name", it) }
        } else if (method != "initialize") {
            builder.header("MCP-Protocol-Version", MCPHttpClient.PROTOCOL_VERSION)
        }
        origin?.let { builder.header("Origin", it) }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun initialize(origin: String?) = post(
        origin, "initialize",
        mapOf(
            "protocolVersion" to MCPHttpClient.PROTOCOL_VERSION,
            "capabilities" to emptyMap<String, Any>(),
            "clientInfo" to mapOf("name" to "test", "version" to "1.0"),
        ),
        modern = false,
    )

    private fun listTools(origin: String?) = post(origin, "tools/list", modern = false)

    private fun discover(origin: String?) = post(origin, "server/discover", modern = true)

    private fun callTool(origin: String?) = post(
        origin, "tools/call",
        mapOf("name" to "list_projects", "arguments" to emptyMap<String, Any>()),
        modern = true,
    )

    private val accepted = listOf(
        null,
        UI_URL,
        // Normalised: host case, default port
        "https://YONTRACK.example.com:443",
        EXTRA_ORIGIN,
    )

    private val foreign = listOf(
        "https://evil.example.com",
        // Under DNS rebinding, the page is served by a foreign name resolving to Yontrack
        "http://localhost:$port",
        "http://yontrack.example.com",
        "null",
    )

    private fun assertResult(response: HttpResponse<String>, message: String) {
        assertEquals(200, response.statusCode(), "$message: ${response.body()}")
        val body = response.body()
        val json = if (body.trimStart().startsWith("{")) {
            body.parseAsJson()
        } else {
            body.lines().first { it.startsWith("data:") }.removePrefix("data:").trim().parseAsJson()
        }
        assertTrue(json.has("result"), "$message: $body")
    }

    private fun assertForbidden(response: HttpResponse<String>, message: String) {
        assertEquals(403, response.statusCode(), "$message: ${response.body()}")
        val json = response.body().parseAsJson()
        assertEquals("2.0", json.path("jsonrpc").asString(), message)
        assertEquals(-32600, json.path("error").path("code").asInt(), message)
    }

    // 2025

    @Test
    fun `2025 - no Origin, the UI URL or a configured origin is accepted`() {
        accepted.forEach { origin ->
            assertResult(initialize(origin), "initialize with $origin")
            assertResult(listTools(origin), "tools/list with $origin")
        }
    }

    @Test
    fun `2025 - any other Origin is forbidden`() {
        foreign.forEach { origin ->
            assertForbidden(initialize(origin), "initialize with $origin")
            assertForbidden(listTools(origin), "tools/list with $origin")
        }
    }

    // 2026-07-28

    @Test
    fun `2026-07-28 - no Origin, the UI URL or a configured origin is accepted`() {
        accepted.forEach { origin ->
            assertResult(discover(origin), "server/discover with $origin")
            assertResult(callTool(origin), "tools/call with $origin")
        }
    }

    @Test
    fun `2026-07-28 - any other Origin is forbidden`() {
        foreign.forEach { origin ->
            assertForbidden(discover(origin), "server/discover with $origin")
            assertForbidden(callTool(origin), "tools/call with $origin")
        }
    }

    // Order of the checks

    @Test
    fun `A foreign Origin is forbidden before the permission is checked`() {
        assertEquals(403, post(null, "server/discover", modern = true, token = token(account(mcp = false))).statusCode())
        assertForbidden(
            post("https://evil.example.com", "server/discover", modern = true, token = token(account(mcp = false))),
            "foreign origin, no McpUse",
        )
    }

    @Test
    fun `The discovery metadata is not concerned`() {
        val response = http.send(
            HttpRequest.newBuilder(URI("$baseUrl/.well-known/oauth-protected-resource/mcp"))
                .header("Origin", "https://evil.example.com")
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, response.statusCode(), response.body())
    }
}
