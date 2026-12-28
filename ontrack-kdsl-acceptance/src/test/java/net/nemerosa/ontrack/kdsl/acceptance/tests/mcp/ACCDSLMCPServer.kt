package net.nemerosa.ontrack.kdsl.acceptance.tests.mcp

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.kdsl.acceptance.tests.ACCProperties
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.email
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.uid
import net.nemerosa.ontrack.kdsl.spec.admin.admin
import net.nemerosa.ontrack.kdsl.spec.admin.agents
import net.nemerosa.ontrack.kdsl.spec.withToken
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The MCP server of Yontrack (#2303), as an MCP client calls it over HTTP - the Streamable HTTP
 * transport, stateless: `initialize`, `tools/list` and `tools/call`, with an `X-Ontrack-Token`, the
 * refusal of a bearer JWT of the identity provider, and the OAuth discovery metadata. The tokens
 * Yontrack issues as the authorization server of its MCP clients are in [ACCDSLMCPOAuth].
 *
 * The test stack enables the server (`ONTRACK_CONFIG_EXTENSION_MCP_ENABLED`). The acceptance tests
 * do not depend on the extension: the ID of the role is spelled out here.
 */
class ACCDSLMCPServer : AbstractACCDSLTestSupport() {

    private val http: HttpClient = HttpClient.newHttpClient()

    private val url: String get() = ACCProperties.Connection.url.trimEnd('/')

    private inner class MCPClient(private val headers: Map<String, String>) {

        private val ids = AtomicInteger()

        fun post(method: String, params: Map<String, Any?> = emptyMap()): HttpResponse<String> {
            val body = mapOf("jsonrpc" to "2.0", "id" to ids.incrementAndGet(), "method" to method, "params" to params)
                .asJson().toString()
            val builder = HttpRequest.newBuilder(URI("$url/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body))
            if (method != "initialize") {
                builder.header("MCP-Protocol-Version", PROTOCOL_VERSION)
            }
            headers.forEach { (name, value) -> builder.header(name, value) }
            return http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        }

        fun call(method: String, params: Map<String, Any?> = emptyMap()): JsonNode {
            val response = post(method, params)
            assertEquals(200, response.statusCode(), "$method: ${response.body()}")
            val body = response.body().trim()
            val json = if (body.startsWith("{")) body.parseAsJson() else
                body.lines().first { it.startsWith("data:") }.removePrefix("data:").trim().parseAsJson()
            assertTrue(json.has("result"), "$method: ${response.body()}")
            return json.path("result")
        }

        fun initialize(): JsonNode = call(
            "initialize",
            mapOf(
                "protocolVersion" to PROTOCOL_VERSION,
                "capabilities" to emptyMap<String, Any>(),
                "clientInfo" to mapOf("name" to "kdsl", "version" to "1.0"),
            ),
        )

        /**
         * The JSON text of the result of a tool
         */
        fun tool(name: String, arguments: Map<String, Any?>): JsonNode {
            val result = call("tools/call", mapOf("name" to name, "arguments" to arguments))
            assertFalse(result.path("isError").asBoolean(false), "$name: $result")
            return result.path("content").path(0).path("text").asString().parseAsJson()
        }
    }

    private fun tokenClient(token: String, extra: Map<String, String> = emptyMap()) =
        MCPClient(mapOf("X-Ontrack-Token" to token) + extra)

    /**
     * A new account holding the `AI_ASSISTANT_USER` role (and so `McpUse`), and one of its tokens
     */
    private fun mcpUser(): Pair<String, String> {
        val account = ontrack.admin.createUser(email = email())
        ontrack.admin.grantGlobalRoleToAccount(account, AI_ASSISTANT_USER)
        ontrack.admin.grantGlobalRoleToAccount(account, READ_ONLY)
        return account.email to ACCProperties.getOrCreateToken(username = account.email)
    }

    /**
     * A bearer JWT of the `admin` user of the realm of the stack, by the password grant
     */
    private fun jwt(): String {
        val form = mapOf(
            "grant_type" to "password",
            "client_id" to "ontrack-client",
            "client_secret" to "ontrack-client-secret",
            "username" to "admin",
            "password" to "admin",
            "scope" to "openid",
        ).entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, Charsets.UTF_8)}" }
        val response = http.send(
            HttpRequest.newBuilder(URI("${ACCProperties.Keycloak.url.trimEnd('/')}/realms/ontrack/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, response.statusCode(), response.body())
        return response.body().parseAsJson().path("access_token").asString()
    }

    @Test
    fun `With a token - initialize, list the tools, call list_projects`() {
        project {
            val (_, token) = mcpUser()
            val mcp = tokenClient(token)
            val init = mcp.initialize()
            assertEquals("yontrack", init.path("serverInfo").path("name").asString())
            val tools = mcp.call("tools/list").path("tools").values().map { it.path("name").asString() }
            assertTrue("list_projects" in tools && "graphql_query" in tools, "Tools: $tools")
            val projects = mcp.tool("list_projects", mapOf("name" to name))
            assertEquals(name, projects.path(0).path("name").asString())
        }
    }

    /**
     * The identity provider authenticates the user, but issues no token to MCP clients any more: only
     * the tokens of Yontrack itself are accepted as bearers on `/mcp` (#2314) - see [ACCDSLMCPOAuth].
     */
    @Test
    fun `A bearer JWT of the identity provider is refused`() {
        val response = MCPClient(mapOf("Authorization" to "Bearer ${jwt()}")).post("tools/list")
        assertEquals(401, response.statusCode(), response.body())
        assertTrue(
            response.headers().firstValue("WWW-Authenticate").orElse("")
                .contains("resource_metadata=\"$url/.well-known/oauth-protected-resource/mcp\""),
        )
    }

    @Test
    fun `Without McpUse, forbidden`() {
        val account = ontrack.admin.createUser(email = email())
        val token = ACCProperties.getOrCreateToken(username = account.email)
        assertEquals(403, tokenClient(token).post("tools/list").statusCode())
    }

    @Test
    fun `The discovery metadata, and the 401 pointing at it`() {
        val metadata = http.send(
            HttpRequest.newBuilder(URI("$url/.well-known/oauth-protected-resource/mcp")).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        assertEquals(200, metadata.statusCode())
        val json = metadata.body().parseAsJson()
        assertEquals("$url/mcp", json.path("resource").asString())
        // Yontrack itself, no longer the identity provider (#2314)
        assertEquals(
            listOf(url),
            json.path("authorization_servers").values().map { it.asString().trimEnd('/') },
            "Yontrack as the authorization server: ${metadata.body()}",
        )
        val anonymous = MCPClient(emptyMap()).post("tools/list")
        assertEquals(401, anonymous.statusCode())
        assertTrue(
            anonymous.headers().firstValue("WWW-Authenticate").orElse("")
                .contains("resource_metadata=\"$url/.well-known/oauth-protected-resource/mcp\""),
        )
    }

    @Test
    fun `An agent token with its session headers reads as the agent`() {
        val (owner, ownerToken) = mcpUser()
        val slug = uid("mcp-").lowercase()
        val agentToken = ontrack.withToken(ownerToken).agents
            .register(slug = slug, displayName = "Claude", tool = "Claude Code")
            .generateToken("mcp")
        val mcp = tokenClient(
            agentToken,
            mapOf(
                "X-Yontrack-Agent-Session" to "session-1",
                "X-Yontrack-Agent-Session-Link" to "https://claude.ai/code/session-1",
            ),
        )
        val user = mcp.tool("graphql_query", mapOf("query" to "{ user { account { email } } }"))
        assertEquals("$slug[agent]", user.path("user").path("account").path("email").asString())
        assertTrue(owner.isNotBlank())
    }

    companion object {
        const val PROTOCOL_VERSION = "2025-06-18"

        /** `AIRoleContributor.AI_ASSISTANT_USER` */
        const val AI_ASSISTANT_USER = "AI_ASSISTANT_USER"

        /** `Roles.GLOBAL_READ_ONLY` */
        const val READ_ONLY = "READ_ONLY"
    }
}
