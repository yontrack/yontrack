package net.nemerosa.ontrack.kdsl.acceptance.tests.mcp

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.kdsl.acceptance.tests.ACCProperties
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.email
import net.nemerosa.ontrack.kdsl.spec.admin.admin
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
 * The documentation of this version through the MCP server (#2313), on the image itself - which
 * ships the corpus in `/app/docs`: the `search_docs` and `read_doc` tools, and the
 * `yontrack://docs/<path>` resources, on both protocol eras (ADR 0027).
 */
class ACCDSLMCPDocs : AbstractACCDSLTestSupport() {

    private val http: HttpClient = HttpClient.newHttpClient()

    private val url: String get() = ACCProperties.Connection.url.trimEnd('/')

    private val ids = AtomicInteger()

    private fun token(): String {
        val account = ontrack.admin.createUser(email = email())
        ontrack.admin.grantGlobalRoleToAccount(account, ACCDSLMCPServer.AI_ASSISTANT_USER)
        return ACCProperties.getOrCreateToken(username = account.email)
    }

    private fun send(token: String, body: Map<String, Any?>, headers: Map<String, String>): JsonNode {
        val builder = HttpRequest.newBuilder(URI("$url/mcp"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .header("X-Ontrack-Token", token)
            .POST(HttpRequest.BodyPublishers.ofString(body.asJson().toString()))
        headers.forEach { (name, value) -> builder.header(name, value) }
        val response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, response.statusCode(), response.body())
        val text = response.body().trim()
        val json = if (text.startsWith("{")) text.parseAsJson() else
            text.lines().first { it.startsWith("data:") }.removePrefix("data:").trim().parseAsJson()
        assertTrue(json.has("result"), text)
        return json.path("result")
    }

    /**
     * A request on the 2025 protocol, after an `initialize`
     */
    private fun call2025(token: String, method: String, params: Map<String, Any?> = emptyMap()): JsonNode =
        send(
            token,
            mapOf("jsonrpc" to "2.0", "id" to ids.incrementAndGet(), "method" to method, "params" to params),
            mapOf("MCP-Protocol-Version" to ACCDSLMCPServer.PROTOCOL_VERSION),
        )

    /**
     * A request on the 2026-07-28 protocol, which needs no `initialize`
     */
    private fun call2026(token: String, method: String, name: String?, params: Map<String, Any?> = emptyMap()): JsonNode =
        send(
            token,
            mapOf(
                "jsonrpc" to "2.0",
                "id" to ids.incrementAndGet(),
                "method" to method,
                "params" to params + mapOf(
                    "_meta" to mapOf(
                        "io.modelcontextprotocol/protocolVersion" to MODERN_PROTOCOL_VERSION,
                        "io.modelcontextprotocol/clientCapabilities" to emptyMap<String, Any>(),
                        "io.modelcontextprotocol/clientInfo" to mapOf("name" to "acceptance-client", "version" to "2.0"),
                    ),
                ),
            ),
            mapOf("MCP-Protocol-Version" to MODERN_PROTOCOL_VERSION, "Mcp-Method" to method) +
                    (name?.let { mapOf("Mcp-Name" to it) } ?: emptyMap()),
        )

    private fun text(result: JsonNode): JsonNode {
        assertFalse(result.path("isError").asBoolean(false), result.toString())
        return result.path("content").path(0).path("text").asString().parseAsJson()
    }

    @Test
    fun `2025 - searching and reading the documentation, with the generated reference`() {
        val token = token()
        call2025(
            token, "initialize", mapOf(
                "protocolVersion" to ACCDSLMCPServer.PROTOCOL_VERSION,
                "capabilities" to emptyMap<String, Any>(),
                "clientInfo" to mapOf("name" to "kdsl", "version" to "1.0"),
            )
        )
        val tools = call2025(token, "tools/list").path("tools").values().map { it.path("name").asString() }
        assertTrue("search_docs" in tools && "read_doc" in tools, "Tools: $tools")

        val search = text(call2025(token, "tools/call", mapOf("name" to "search_docs", "arguments" to mapOf("query" to "how to configure auto versioning"))))
        val first = search.path("hits").path(0)
        assertEquals("content/integrations/auto-versioning/auto-versioning.md", first.path("path").asString(), search.toString())
        assertTrue(first.path("url").asString().startsWith("https://docs.yontrack.com/"), first.toString())

        // The generated reference is in the image
        val datetime = text(call2025(token, "tools/call", mapOf("name" to "search_docs", "arguments" to mapOf("query" to "datetime"))))
        val generated = datetime.path("hits").values().map { it.path("path").asString() }
        assertTrue("content/generated/templating/functions/templating-function-datetime.md" in generated, "Hits: $generated")

        val page = text(call2025(token, "tools/call", mapOf("name" to "read_doc", "arguments" to mapOf("path" to first.path("path").asString()))))
        assertTrue(page.path("content").asString().contains("auto-versioning", ignoreCase = true))

        val resources = call2025(token, "resources/list").path("resources").values().map { it.path("uri").asString() }
        assertTrue("yontrack://schema" in resources, "Resources: $resources")
        assertTrue(DOC_URI in resources, "Resources: ${resources.take(20)}")
        val content = call2025(token, "resources/read", mapOf("uri" to DOC_URI)).path("contents").path(0)
        assertEquals("text/markdown", content.path("mimeType").asString())
        assertTrue(content.path("text").asString().isNotBlank())
    }

    @Test
    fun `2026-07-28 - the documentation tools and resources`() {
        val token = token()
        val tools = call2026(token, "tools/list", null).path("tools").values().map { it.path("name").asString() }
        assertTrue("search_docs" in tools && "read_doc" in tools, "Tools: $tools")
        val search = text(
            call2026(token, "tools/call", "search_docs", mapOf("name" to "search_docs", "arguments" to mapOf("query" to "MCP write modes")))
        )
        assertTrue(search.path("hits").size() > 0, search.toString())

        val resources = call2026(token, "resources/list", null).path("resources").values().map { it.path("uri").asString() }
        assertTrue(DOC_URI in resources, "Resources: ${resources.take(20)}")
        val content = call2026(token, "resources/read", DOC_URI, mapOf("uri" to DOC_URI)).path("contents").path(0)
        assertTrue(content.path("text").asString().isNotBlank(), content.toString())
    }

    companion object {
        const val MODERN_PROTOCOL_VERSION = "2026-07-28"
        const val DOC_URI = "yontrack://docs/content/mcp/index.md"
    }
}
