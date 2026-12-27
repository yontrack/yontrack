package net.nemerosa.ontrack.boot.mcp

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.AgentSessionHeaders
import net.nemerosa.ontrack.model.structure.TokensConstants
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.atomic.AtomicInteger

/**
 * An MCP client over the Streamable HTTP transport, as small as a stateless server allows: every
 * JSON-RPC request is one `POST /mcp`, answered on its own.
 */
class MCPHttpClient(
    private val port: Int,
    private val headers: Map<String, String>,
) {

    private val client: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    private val ids = AtomicInteger()

    /**
     * Sends a JSON-RPC request, and returns the HTTP response
     */
    fun post(method: String, params: Map<String, Any?> = emptyMap()): HttpResponse<String> {
        val body = mapOf(
            "jsonrpc" to "2.0",
            "id" to ids.incrementAndGet(),
            "method" to method,
            "params" to params,
        ).asJson().toString()
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/mcp"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .POST(HttpRequest.BodyPublishers.ofString(body))
        if (method != "initialize") {
            builder.header("MCP-Protocol-Version", PROTOCOL_VERSION)
        }
        headers.forEach { (name, value) -> builder.header(name, value) }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    /**
     * Sends a JSON-RPC request, and returns its `result`
     *
     * @throws AssertionError When the answer is not a `200` with a result
     */
    fun call(method: String, params: Map<String, Any?> = emptyMap()): JsonNode {
        val response = post(method, params)
        if (response.statusCode() != 200) {
            throw AssertionError("$method: HTTP ${response.statusCode()} ${response.body()}")
        }
        val json = parse(response.body())
        if (!json.has("result")) {
            throw AssertionError("$method: no result: ${response.body()}")
        }
        return json.path("result")
    }

    fun initialize(): JsonNode = call(
        "initialize",
        mapOf(
            "protocolVersion" to PROTOCOL_VERSION,
            "capabilities" to emptyMap<String, Any>(),
            "clientInfo" to mapOf("name" to "test", "version" to "1.0"),
        ),
    )

    fun listTools(): JsonNode = call("tools/list").path("tools")

    fun callTool(name: String, arguments: Map<String, Any?> = emptyMap()): JsonNode =
        call("tools/call", mapOf("name" to name, "arguments" to arguments))

    /**
     * A JSON response, or the data of the first event of an event stream
     */
    private fun parse(body: String): JsonNode =
        if (body.trimStart().startsWith("{")) {
            body.parseAsJson()
        } else {
            body.lines().first { it.startsWith("data:") }.removePrefix("data:").trim().parseAsJson()
        }

    companion object {
        const val PROTOCOL_VERSION = "2025-06-18"

        fun token(port: Int, token: String, sessionId: String? = null, sessionLink: String? = null) = MCPHttpClient(
            port,
            buildMap {
                put(TokensConstants.HTTP_ONTRACK_TOKEN, token)
                sessionId?.let { put(AgentSessionHeaders.HTTP_AGENT_SESSION, it) }
                sessionLink?.let { put(AgentSessionHeaders.HTTP_AGENT_SESSION_LINK, it) }
            },
        )

        fun bearer(port: Int, jwt: String) = MCPHttpClient(port, mapOf("Authorization" to "Bearer $jwt"))

        fun anonymous(port: Int) = MCPHttpClient(port, emptyMap())
    }
}
