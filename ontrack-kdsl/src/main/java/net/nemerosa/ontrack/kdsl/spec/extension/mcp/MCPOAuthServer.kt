package net.nemerosa.ontrack.kdsl.spec.extension.mcp

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.kdsl.connector.Connector
import net.nemerosa.ontrack.kdsl.spec.Ontrack
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.*
import java.util.concurrent.atomic.AtomicInteger

/**
 * The machine end points of the OAuth authorization server of the MCP server (#2314), and `/mcp`
 * itself, as an MCP client calls them: no Yontrack credentials, plain HTTP. Every call answers its
 * status and its body, whatever the status: refusals are what a test looks at.
 *
 * The consent itself is given through GraphQL, see [MCPOAuthMgt].
 *
 * @param url Base URL of the instance, the one the MCP client is given
 */
class MCPOAuthServer(url: String) {

    private val url = url.trimEnd('/')

    private val http: HttpClient = HttpClient.newHttpClient()

    private val ids = AtomicInteger()

    /** The URL of the MCP server, and the `resource` of its tokens (RFC 8707) */
    val resource: String get() = "$url/mcp"

    /** `GET /.well-known/oauth-protected-resource/mcp` (RFC 9728) */
    fun protectedResourceMetadata(): MCPOAuthResponse = get("/.well-known/oauth-protected-resource/mcp")

    /** `GET /.well-known/oauth-authorization-server` (RFC 8414) */
    fun authorizationServerMetadata(): MCPOAuthResponse = get("/.well-known/oauth-authorization-server")

    /**
     * `POST /oauth/register`, a dynamic client registration of a public client (RFC 7591).
     */
    fun register(
        clientName: String,
        redirectUris: List<String>,
        clientUri: String? = null,
        logoUri: String? = null,
    ): MCPOAuthResponse = send(
        HttpRequest.newBuilder(URI("$url/oauth/register"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    (mapOf(
                        "client_name" to clientName,
                        "redirect_uris" to redirectUris,
                        "token_endpoint_auth_method" to "none",
                        "grant_types" to listOf("authorization_code", "refresh_token"),
                        "response_types" to listOf("code"),
                    ) + listOfNotNull(
                        clientUri?.let { "client_uri" to it },
                        logoUri?.let { "logo_uri" to it },
                    )).asJson().toString()
                )
            )
            .build()
    )

    /**
     * `POST /oauth/token` with `grant_type=authorization_code`
     */
    fun exchangeCode(
        clientId: String,
        code: String,
        redirectUri: String,
        codeVerifier: String,
        resource: String? = this.resource,
    ): MCPOAuthResponse = form(
        "/oauth/token",
        listOfNotNull(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to redirectUri,
            "client_id" to clientId,
            "code_verifier" to codeVerifier,
            resource?.let { "resource" to it },
        ),
    )

    /**
     * `POST /oauth/token` with `grant_type=refresh_token`
     */
    fun refresh(
        clientId: String,
        refreshToken: String,
        resource: String? = this.resource,
    ): MCPOAuthResponse = form(
        "/oauth/token",
        listOfNotNull(
            "grant_type" to "refresh_token",
            "refresh_token" to refreshToken,
            "client_id" to clientId,
            resource?.let { "resource" to it },
        ),
    )

    /**
     * `POST /oauth/revoke` (RFC 7009)
     *
     * @param tokenTypeHint `access_token` or `refresh_token`
     */
    fun revoke(
        clientId: String,
        token: String,
        tokenTypeHint: String? = null,
    ): MCPOAuthResponse = form(
        "/oauth/revoke",
        listOfNotNull(
            "token" to token,
            tokenTypeHint?.let { "token_type_hint" to it },
            "client_id" to clientId,
        ),
    )

    /**
     * One JSON-RPC call of `/mcp`, with the given headers - `Authorization: Bearer <access token>`
     * for a token of this server. The MCP server is stateless: no initialisation is needed.
     */
    fun mcp(
        method: String,
        params: Map<String, Any?> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): MCPOAuthResponse {
        val body = mapOf("jsonrpc" to "2.0", "id" to ids.incrementAndGet(), "method" to method, "params" to params)
            .asJson().toString()
        val builder = HttpRequest.newBuilder(URI(resource))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .header("MCP-Protocol-Version", MCP_PROTOCOL_VERSION)
            .POST(HttpRequest.BodyPublishers.ofString(body))
        headers.forEach { (name, value) -> builder.header(name, value) }
        return send(builder.build())
    }

    /**
     * [mcp] with a bearer token
     */
    fun mcpWithBearer(
        accessToken: String,
        method: String,
        params: Map<String, Any?> = emptyMap(),
    ): MCPOAuthResponse = mcp(method, params, mapOf("Authorization" to "Bearer $accessToken"))

    /**
     * A GraphQL query with a bearer token - which the access tokens of this server are not valid for
     */
    fun graphqlWithBearer(accessToken: String, query: String): MCPOAuthResponse = send(
        HttpRequest.newBuilder(URI("$url/graphql"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $accessToken")
            .POST(HttpRequest.BodyPublishers.ofString(mapOf("query" to query).asJson().toString()))
            .build()
    )

    private fun get(path: String): MCPOAuthResponse = send(
        HttpRequest.newBuilder(URI("$url$path")).header("Accept", "application/json").GET().build()
    )

    private fun form(path: String, fields: List<Pair<String, String>>): MCPOAuthResponse = send(
        HttpRequest.newBuilder(URI("$url$path"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Accept", "application/json")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    fields.joinToString("&") { (name, value) ->
                        "${URLEncoder.encode(name, Charsets.UTF_8)}=${URLEncoder.encode(value, Charsets.UTF_8)}"
                    }
                )
            )
            .build()
    )

    private fun send(request: HttpRequest): MCPOAuthResponse {
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        return MCPOAuthResponse(
            status = response.statusCode(),
            headers = response.headers().map(),
            text = response.body() ?: "",
        )
    }

    companion object {
        /** The MCP protocol version the KDSL speaks */
        const val MCP_PROTOCOL_VERSION = "2025-06-18"
    }
}

/**
 * The OAuth authorization server of the MCP server, over HTTP, at the URL of this client.
 */
val Ontrack.mcpOAuthServer: MCPOAuthServer get() = MCPOAuthServer(connector.url)

/**
 * The OAuth authorization server of the MCP server, over HTTP, at the URL of this connector.
 */
val Connector.mcpOAuthServer: MCPOAuthServer get() = MCPOAuthServer(url)

/**
 * Answer of an end point of [MCPOAuthServer].
 *
 * @property status HTTP status
 * @property headers Headers, by lowercase name
 * @property text Body, as text
 */
class MCPOAuthResponse(
    val status: Int,
    val headers: Map<String, List<String>>,
    val text: String,
) {
    /**
     * First value of a header
     */
    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()

    /**
     * The body as JSON - for an answer of `/mcp` in SSE, the JSON of its first `data:` line.
     */
    val json: JsonNode by lazy {
        val body = text.trim()
        if (body.startsWith("{") || body.startsWith("[")) {
            body.parseAsJson()
        } else {
            body.lines().firstOrNull { it.startsWith("data:") }
                ?.removePrefix("data:")?.trim()?.parseAsJson()
                ?: error("Not a JSON answer ($status): $text")
        }
    }

    /**
     * The OAuth `error` code of a refusal (RFC 6749 §5.2), if any
     */
    val error: String? get() = json.path("error").takeIf { it.isString }?.asString()

    /**
     * Checks the status is 2xx
     */
    fun success(): MCPOAuthResponse = apply {
        check(status in 200..299) { "Expected a success, got $status: $text" }
    }

    /**
     * The token response of a successful exchange or refresh
     */
    fun tokens(): MCPOAuthTokens {
        success()
        return MCPOAuthTokens(
            accessToken = json.path("access_token").asString(),
            tokenType = json.path("token_type").asString(),
            expiresIn = json.path("expires_in").asLong(),
            refreshToken = json.path("refresh_token").asString(),
            scope = json.path("scope").asString(),
        )
    }
}

/**
 * Tokens of a token response
 */
data class MCPOAuthTokens(
    val accessToken: String,
    val tokenType: String,
    val expiresIn: Long,
    val refreshToken: String,
    val scope: String,
)

/**
 * A PKCE pair (RFC 7636), S256: a random verifier, and its challenge.
 */
data class MCPOAuthPKCE(
    val verifier: String,
    val challenge: String,
) {
    companion object {
        private val random = SecureRandom()

        /**
         * A new pair, its verifier made of 32 random bytes in URL-safe base64 - 43 characters
         */
        fun generate(): MCPOAuthPKCE {
            val bytes = ByteArray(32).also { random.nextBytes(it) }
            val verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            return MCPOAuthPKCE(verifier = verifier, challenge = challengeOf(verifier))
        }

        /**
         * The S256 challenge of a verifier
         */
        fun challengeOf(verifier: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            )
    }
}
