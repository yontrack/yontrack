package net.nemerosa.ontrack.boot.mcp

import com.sun.net.httpserver.HttpServer
import net.nemerosa.ontrack.boot.Application
import net.nemerosa.ontrack.extension.ai.license.AILicensedFeatureProvider.Companion.FEATURE_AI
import net.nemerosa.ontrack.extension.license.DevLicenseService
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthAuthorizationRequestInput
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthService
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthTokens
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import tools.jackson.databind.JsonNode
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Yontrack as the authorization server of its MCP clients (#2314), over HTTP: the metadata, the
 * registration, a metadata document served by the test, the approval as the user (the mutation of
 * the consent page, through its service), the token endpoint, `/mcp` with the access token, the
 * rotation, the revocation, and the bearer tokens `/mcp` refuses.
 */
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "ontrack.config.extension.mcp.enabled=true",
        // The metadata document of the test is served in plain http, on the loopback
        "ontrack.config.extension.mcp.oauth.cimd.allow-http=true",
        "ontrack.config.extension.mcp.oauth.cimd.allow-private-addresses=true",
    ],
)
class MCPOAuthHttpIT : AbstractMCPHttpIT() {

    @Autowired
    private lateinit var mcpOAuthService: MCPOAuthService

    @Autowired
    private lateinit var devLicenseService: DevLicenseService

    private val http: HttpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()

    private val redirectUri = "http://127.0.0.1:33418/callback"
    private val verifier = "verifier-" + "x".repeat(40) + uid("")
    private val challenge = MCPOAuthTokens.s256Challenge(verifier)

    private fun post(path: String, contentType: String, body: String, headers: Map<String, String> = emptyMap()): HttpResponse<String> =
        http.send(
            HttpRequest.newBuilder(URI("$baseUrl$path"))
                .header("Content-Type", contentType)
                .apply { headers.forEach { (n, v) -> header(n, v) } }
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )

    private fun form(path: String, parameters: Map<String, String>): HttpResponse<String> =
        post(
            path,
            "application/x-www-form-urlencoded",
            parameters.entries.joinToString("&") { (n, v) ->
                "${URLEncoder.encode(n, Charsets.UTF_8)}=${URLEncoder.encode(v, Charsets.UTF_8)}"
            },
        )

    private fun register(): String {
        val response = post(
            "/oauth/register",
            "application/json",
            mapOf("client_name" to "HTTP client", "redirect_uris" to listOf(redirectUri)).asJson().toString(),
        )
        assertEquals(201, response.statusCode(), response.body())
        val json = response.body().parseAsJson()
        assertEquals("none", json.path("token_endpoint_auth_method").asString())
        assertEquals(listOf(redirectUri), json.path("redirect_uris").values().map { it.asString() })
        return json.path("client_id").asString()
    }

    private fun approve(account: Account, clientId: String, redirect: String = redirectUri): String {
        val outcome = asFixedAccount(account).call {
            mcpOAuthService.approveAuthorization(
                MCPOAuthAuthorizationRequestInput(
                    clientId = clientId,
                    redirectUri = redirect,
                    responseType = "code",
                    codeChallenge = challenge,
                    codeChallengeMethod = "S256",
                    state = "st",
                )
            )
        }
        val uri = outcome.redirectUri ?: error("No redirect: ${outcome.error}")
        return URI(uri).rawQuery.split('&').first { it.startsWith("code=") }.removePrefix("code=")
    }

    private fun exchange(clientId: String, code: String, codeVerifier: String = verifier, redirect: String = redirectUri) =
        form(
            "/oauth/token",
            mapOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to redirect,
                "client_id" to clientId,
                "code_verifier" to codeVerifier,
            ),
        )

    private fun tokens(response: HttpResponse<String>): JsonNode {
        assertEquals(200, response.statusCode(), response.body())
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""))
        return response.body().parseAsJson()
    }

    private fun mcp(accessToken: String) = MCPHttpClient.bearer(port, accessToken)

    // Metadata

    @Test
    fun `The metadata of the authorization server`() {
        val response = get("/.well-known/oauth-authorization-server")
        assertEquals(200, response.statusCode())
        val metadata = response.body().parseAsJson()
        assertEquals(baseUrl, metadata.path("issuer").asString())
        assertTrue(metadata.path("authorization_endpoint").asString().endsWith("/oauth/authorize"))
        assertEquals("$baseUrl/oauth/token", metadata.path("token_endpoint").asString())
        assertEquals("$baseUrl/oauth/register", metadata.path("registration_endpoint").asString())
        assertEquals("$baseUrl/oauth/revoke", metadata.path("revocation_endpoint").asString())
        assertEquals(listOf("S256"), metadata.path("code_challenge_methods_supported").values().map { it.asString() })
        assertEquals(listOf("mcp"), metadata.path("scopes_supported").values().map { it.asString() })
        assertEquals(listOf("none"), metadata.path("token_endpoint_auth_methods_supported").values().map { it.asString() })
        assertTrue(metadata.path("client_id_metadata_document_supported").asBoolean())
    }

    @Test
    fun `The protected resource names Yontrack as its authorization server`() {
        val metadata = get("/.well-known/oauth-protected-resource/mcp").body().parseAsJson()
        assertEquals("$baseUrl/mcp", metadata.path("resource").asString())
        assertEquals(listOf(baseUrl), metadata.path("authorization_servers").values().map { it.asString() })
    }

    @Test
    fun `Without the licence, the endpoints are not found`() {
        devLicenseService.setFeatureEnabled(FEATURE_AI, false)
        try {
            assertEquals(404, get("/.well-known/oauth-authorization-server").statusCode())
            assertEquals(404, post("/oauth/register", "application/json", "{}").statusCode())
            assertEquals(404, form("/oauth/token", mapOf("grant_type" to "refresh_token")).statusCode())
            assertEquals(404, form("/oauth/revoke", mapOf("token" to "x")).statusCode())
        } finally {
            devLicenseService.setFeatureEnabled(FEATURE_AI, true)
        }
    }

    @Test
    fun `Registration errors`() {
        val response = post(
            "/oauth/register",
            "application/json",
            """{"redirect_uris": ["http://evil.example.com/cb"]}""",
        )
        assertEquals(400, response.statusCode())
        assertEquals("invalid_redirect_uri", response.body().parseAsJson().path("error").asString())
        assertEquals(400, post("/oauth/register", "application/json", "not json").statusCode())
    }

    // Full flow

    @Test
    fun `DCR, approval, token, MCP call, rotation, replay, revocation`() {
        val account = account()
        val clientId = register()
        val code = approve(account, clientId)
        // Wrong verifier
        val wrong = exchange(clientId, approve(account, clientId), codeVerifier = "w".repeat(60))
        assertEquals(400, wrong.statusCode())
        assertEquals("no-store", wrong.headers().firstValue("Cache-Control").orElse(""))
        assertEquals("invalid_grant", wrong.body().parseAsJson().path("error").asString())
        // Exchange
        val first = tokens(exchange(clientId, code))
        assertEquals("Bearer", first.path("token_type").asString())
        assertEquals("mcp", first.path("scope").asString())
        assertEquals(3600, first.path("expires_in").asInt())
        val access = first.path("access_token").asString()
        val refresh = first.path("refresh_token").asString()
        // The MCP server as the account
        val result = mcp(access).callTool("graphql_query", mapOf("query" to "{ user { account { email } } }"))
        assertEquals(
            account.email,
            result.path("content").path(0).path("text").asString().parseAsJson().path("user").path("account").path("email").asString(),
        )
        // The last use is recorded at once
        val grant = asFixedAccount(account).call { mcpOAuthService.getGrants(null) }.single()
        assertTrue(grant.grant.lastUsed != null)
        // Only /mcp accepts the token
        val graphql = post("/graphql", "application/json", """{"query": "{ user { account { email } } }"}""", mapOf("Authorization" to "Bearer $access"))
        assertEquals(401, graphql.statusCode())
        // Rotation
        val second = tokens(form("/oauth/token", mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId)))
        assertNotEquals(refresh, second.path("refresh_token").asString())
        val access2 = second.path("access_token").asString()
        assertEquals(200, mcp(access2).post("tools/list").statusCode())
        // Revocation of the access token
        assertEquals(200, form("/oauth/revoke", mapOf("token" to access2, "client_id" to clientId)).statusCode())
        val revoked = mcp(access2).post("tools/list")
        assertEquals(401, revoked.statusCode())
        val header = revoked.headers().firstValue("WWW-Authenticate").orElse("")
        assertTrue(header.contains("""error="invalid_token""""), header)
        assertTrue(header.contains("""resource_metadata="$baseUrl/.well-known/oauth-protected-resource/mcp""""), header)
        // Replay of the rotated refresh token: the grant is revoked
        val replay = form("/oauth/token", mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId))
        assertEquals(400, replay.statusCode())
        assertEquals("invalid_grant", replay.body().parseAsJson().path("error").asString())
        assertEquals(401, mcp(access).post("tools/list").statusCode())
        val third = form("/oauth/token", mapOf("grant_type" to "refresh_token", "refresh_token" to second.path("refresh_token").asString(), "client_id" to clientId))
        assertEquals(400, third.statusCode())
        // Revoking an unknown token is fine
        assertEquals(200, form("/oauth/revoke", mapOf("token" to "unknown")).statusCode())
    }

    @Test
    fun `CIMD - a metadata document served by the test`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val url = "http://127.0.0.1:${server.address.port}/client/metadata.json"
        server.createContext("/client/metadata.json") { exchange ->
            val body = mapOf(
                "client_id" to url,
                "client_name" to "Document client",
                "redirect_uris" to listOf(redirectUri),
            ).asJson().toString().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.responseHeaders.add("Cache-Control", "max-age=600")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val account = account()
            val check = asFixedAccount(account).call {
                mcpOAuthService.checkAuthorization(
                    MCPOAuthAuthorizationRequestInput(
                        clientId = url,
                        redirectUri = redirectUri,
                        responseType = "code",
                        codeChallenge = challenge,
                        codeChallengeMethod = "S256",
                    )
                )
            }
            assertEquals("Document client", check.request?.client?.name, check.toString())
            val code = approve(account, url)
            val tokens = tokens(exchange(url, code))
            assertEquals(200, mcp(tokens.path("access_token").asString()).post("tools/list").statusCode())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `CIMD - a document which cannot be fetched is an error kept on the page`() {
        val check = asFixedAccount(account()).call {
            mcpOAuthService.checkAuthorization(
                MCPOAuthAuthorizationRequestInput(
                    clientId = "http://127.0.0.1:1/client/metadata.json",
                    redirectUri = redirectUri,
                    responseType = "code",
                    codeChallenge = challenge,
                    codeChallengeMethod = "S256",
                )
            )
        }
        assertEquals("invalid_client", check.error?.code)
        assertEquals(null, check.error?.redirectUri)
    }

    @Test
    fun `The secrets are refused in the URL of the token and revocation endpoints`() {
        val clientId = register()
        val code = approve(account(), clientId)
        listOf("code", "code_verifier", "refresh_token").forEach { name ->
            val response = form(
                "/oauth/token?$name=x",
                mapOf(
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "redirect_uri" to redirectUri,
                    "client_id" to clientId,
                    "code_verifier" to verifier,
                ),
            )
            assertEquals(400, response.statusCode(), name)
            assertEquals("invalid_request", response.body().parseAsJson().path("error").asString(), name)
        }
        val revoke = form("/oauth/revoke?token=x", mapOf("client_id" to clientId))
        assertEquals(400, revoke.statusCode())
        assertEquals("invalid_request", revoke.body().parseAsJson().path("error").asString())
        // The other parameters of the URL are ignored: only the body counts
        val ignored = form("/oauth/token?grant_type=authorization_code", mapOf("client_id" to clientId))
        assertEquals(400, ignored.statusCode())
        assertEquals("grant_type is missing.", ignored.body().parseAsJson().path("error_description").asString())
        // The code was not consumed by the refused requests
        assertEquals(200, exchange(clientId, code).statusCode())
    }

    // Other bearers

    @Test
    fun `A garbage bearer is refused on the MCP server, pointing at the metadata`() {
        val response = mcp("not-a-token").post("tools/list")
        assertEquals(401, response.statusCode())
        val header = response.headers().firstValue("WWW-Authenticate").orElse("")
        assertTrue(header.contains("""error="invalid_token""""), header)
        assertTrue(header.contains("resource_metadata"), header)
    }

    @Test
    fun `An X-Ontrack-Token is still accepted on the MCP server`() {
        assertEquals(200, client().post("tools/list").statusCode())
    }

    @Test
    fun `A user without McpUse cannot authorize a client`() {
        val clientId = register()
        val outcome = asFixedAccount(account(mcp = false)).call {
            mcpOAuthService.approveAuthorization(
                MCPOAuthAuthorizationRequestInput(
                    clientId = clientId,
                    redirectUri = redirectUri,
                    responseType = "code",
                    codeChallenge = challenge,
                    codeChallengeMethod = "S256",
                )
            )
        }
        assertEquals(null, outcome.redirectUri)
        assertEquals("access_denied", outcome.error?.code)
        assertFalse(outcome.error?.redirectUri != null)
    }
}
