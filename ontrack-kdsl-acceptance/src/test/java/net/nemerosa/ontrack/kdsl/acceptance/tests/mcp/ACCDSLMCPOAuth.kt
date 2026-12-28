package net.nemerosa.ontrack.kdsl.acceptance.tests.mcp

import net.nemerosa.ontrack.kdsl.acceptance.tests.ACCProperties
import net.nemerosa.ontrack.kdsl.acceptance.tests.AbstractACCDSLTestSupport
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.email
import net.nemerosa.ontrack.kdsl.acceptance.tests.support.uid
import net.nemerosa.ontrack.kdsl.spec.Ontrack
import net.nemerosa.ontrack.kdsl.spec.admin.Account
import net.nemerosa.ontrack.kdsl.spec.admin.admin
import net.nemerosa.ontrack.kdsl.spec.extension.mcp.MCPOAuthAuthorization
import net.nemerosa.ontrack.kdsl.spec.extension.mcp.MCPOAuthPKCE
import net.nemerosa.ontrack.kdsl.spec.extension.mcp.MCPOAuthServer
import net.nemerosa.ontrack.kdsl.spec.extension.mcp.MCPOAuthTokens
import net.nemerosa.ontrack.kdsl.spec.extension.mcp.mcpOAuth
import net.nemerosa.ontrack.kdsl.spec.withToken
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Yontrack as the OAuth 2.1 authorization server of its MCP clients (#2314), as an MCP client goes
 * through it, without a browser: the two metadata documents, a dynamic client registration, the
 * approval through the GraphQL mutation the consent page at `/oauth/authorize` uses - as the test
 * user - the token exchange with PKCE, `/mcp` with the access token, the refresh with rotation, the
 * revocation, and the authorized clients listed and revoked through the KDSL.
 *
 * **CIMD.** A client identified by a Client ID Metadata Document is only checked for its refusal
 * here: its client ID must be an `https` URL the backend fetches, and the backend runs in a container
 * of the stack, which reaches no server this test could start over TLS on the host. The fetch, the
 * validation and the cache of a document are covered by the integration tests of the extension.
 *
 * The acceptance tests do not depend on the extension: the IDs of the roles are spelled out in
 * [ACCDSLMCPServer].
 */
class ACCDSLMCPOAuth : AbstractACCDSLTestSupport() {

    private val url: String get() = ACCProperties.Connection.url.trimEnd('/')

    private val server: MCPOAuthServer get() = MCPOAuthServer(url)

    /**
     * A loopback redirect URI, as a desktop client gives - never called: the code is read from the
     * redirect URI the approval answers.
     */
    private val redirectUri = "http://127.0.0.1:43123/callback"

    /**
     * A new account holding `McpUse`, and the instance as seen through one of its tokens - the user
     * approving on the consent page.
     */
    private fun mcpUser(): Pair<Account, Ontrack> {
        val account = ontrack.admin.createUser(email = email())
        ontrack.admin.grantGlobalRoleToAccount(account, ACCDSLMCPServer.AI_ASSISTANT_USER)
        ontrack.admin.grantGlobalRoleToAccount(account, ACCDSLMCPServer.READ_ONLY)
        val token = ACCProperties.getOrCreateToken(username = account.email)
        return account to ontrack.withToken(token)
    }

    /**
     * A client registered by DCR
     */
    private fun register(name: String = uid("MCP client ")): String {
        val registration = server.register(clientName = name, redirectUris = listOf(redirectUri))
        assertEquals(201, registration.status, registration.text)
        assertEquals(name, registration.json.path("client_name").asString())
        assertEquals("none", registration.json.path("token_endpoint_auth_method").asString())
        return registration.json.path("client_id").asString().also {
            assertTrue(it.isNotBlank() && !it.startsWith("http"), "Random client ID: $it")
        }
    }

    private fun authorization(clientId: String, pkce: MCPOAuthPKCE, state: String = uid("state-")) =
        MCPOAuthAuthorization(
            clientId = clientId,
            redirectUri = redirectUri,
            codeChallenge = pkce.challenge,
            codeChallengeMethod = "S256",
            scope = "mcp",
            resource = server.resource,
            state = state,
        )

    /**
     * The whole flow, up to the tokens: registration, approval, exchange
     */
    private fun connect(user: Ontrack, clientName: String = uid("MCP client ")): Pair<String, MCPOAuthTokens> {
        val clientId = register(clientName)
        val pkce = MCPOAuthPKCE.generate()
        val code = user.mcpOAuth.approve(authorization(clientId, pkce)).code
        return clientId to server.exchangeCode(clientId, code, redirectUri, pkce.verifier).tokens()
    }

    private fun assertMcpAccepted(accessToken: String) {
        val response = server.mcpWithBearer(accessToken, "tools/list")
        assertEquals(200, response.status, response.text)
        val tools = response.json.path("result").path("tools").values().map { it.path("name").asString() }
        assertTrue("list_projects" in tools, "Tools: $tools")
    }

    private fun assertMcpRefused(accessToken: String) {
        val response = server.mcpWithBearer(accessToken, "tools/list")
        assertEquals(401, response.status, response.text)
        val authenticate = response.header("WWW-Authenticate") ?: ""
        assertTrue("invalid_token" in authenticate, "WWW-Authenticate: $authenticate")
        assertTrue(
            "resource_metadata=\"$url/.well-known/oauth-protected-resource/mcp\"" in authenticate,
            "WWW-Authenticate: $authenticate",
        )
    }

    @Test
    fun `The protected resource names Yontrack as its authorization server, which publishes its metadata`() {
        val resource = server.protectedResourceMetadata()
        assertEquals(200, resource.status, resource.text)
        assertEquals("$url/mcp", resource.json.path("resource").asString())
        assertEquals(
            listOf(url),
            resource.json.path("authorization_servers").values().map { it.asString().trimEnd('/') },
            "Yontrack, not the identity provider: ${resource.text}",
        )

        val metadata = server.authorizationServerMetadata()
        assertEquals(200, metadata.status, metadata.text)
        val json = metadata.json
        assertEquals(url, json.path("issuer").asString().trimEnd('/'))
        assertTrue(
            json.path("authorization_endpoint").asString().endsWith("/oauth/authorize"),
            "Authorization end point on the UI: ${metadata.text}",
        )
        assertEquals("$url/oauth/token", json.path("token_endpoint").asString())
        assertEquals("$url/oauth/register", json.path("registration_endpoint").asString())
        assertEquals("$url/oauth/revoke", json.path("revocation_endpoint").asString())
        assertEquals(listOf("code"), json.path("response_types_supported").values().map { it.asString() })
        assertEquals(
            setOf("authorization_code", "refresh_token"),
            json.path("grant_types_supported").values().map { it.asString() }.toSet(),
        )
        assertEquals(listOf("S256"), json.path("code_challenge_methods_supported").values().map { it.asString() })
        assertEquals(listOf("none"), json.path("token_endpoint_auth_methods_supported").values().map { it.asString() })
        assertEquals(listOf("mcp"), json.path("scopes_supported").values().map { it.asString() })
        assertTrue(json.path("client_id_metadata_document_supported").asBoolean(false), metadata.text)
    }

    @Test
    fun `DCR, approval, PKCE, MCP call, refresh with rotation, replay revoking the grant`() {
        val (account, user) = mcpUser()
        val clientName = uid("MCP client ")
        val clientId = register(clientName)

        // What the consent page shows
        val pkce = MCPOAuthPKCE.generate()
        val check = user.mcpOAuth.check(authorization(clientId, pkce))
        assertNull(check.error, "No error: ${check.error}")
        val request = assertNotNull(check.request)
        assertEquals(clientName, request.client.name)
        assertEquals("DCR", request.client.kind)
        assertEquals(clientId, request.client.clientId)
        assertEquals(redirectUri, request.redirectUri)
        assertEquals("127.0.0.1", request.redirectHost)
        assertEquals("mcp", request.scope)
        assertEquals(server.resource, request.resource.trimEnd('/'))
        assertEquals(false, request.alreadyGranted)

        // Approve: the browser is sent back to the client with a code and the state
        val approval = user.mcpOAuth.approve(authorization(clientId, pkce, state = "state-1"))
        assertNull(approval.error)
        val redirect = assertNotNull(approval.redirectUri)
        assertTrue(redirect.startsWith("$redirectUri?"), "Redirect: $redirect")
        assertEquals("state-1", approval.parameters["state"])
        assertTrue(approval.code.startsWith("ytac_"), "Code: ${approval.code}")

        // A wrong verifier is refused
        val wrong = server.exchangeCode(clientId, approval.code, redirectUri, MCPOAuthPKCE.generate().verifier)
        assertEquals(400, wrong.status, wrong.text)
        assertEquals("invalid_grant", wrong.error)
        assertEquals("no-store", wrong.header("Cache-Control"))

        // The consent is remembered: no consent card, a new code at once
        val pkce2 = MCPOAuthPKCE.generate()
        assertEquals(true, user.mcpOAuth.check(authorization(clientId, pkce2)).request?.alreadyGranted)
        val code = user.mcpOAuth.approve(authorization(clientId, pkce2)).code

        // The exchange, with the right verifier
        val tokens = server.exchangeCode(clientId, code, redirectUri, pkce2.verifier).tokens()
        assertTrue(tokens.accessToken.startsWith("ytat_"), "Access token: ${tokens.accessToken}")
        assertTrue(tokens.refreshToken.startsWith("ytrt_"), "Refresh token: ${tokens.refreshToken}")
        assertEquals("Bearer", tokens.tokenType)
        assertEquals("mcp", tokens.scope)
        assertTrue(tokens.expiresIn > 0)

        // /mcp, with the access token
        assertMcpAccepted(tokens.accessToken)
        // ... which nothing else accepts
        val graphql = server.graphqlWithBearer(tokens.accessToken, "{ user { account { email } } }")
        assertEquals(401, graphql.status, "GraphQL refuses an access token of the MCP server: ${graphql.text}")

        // The grant, as the user sees it, used once
        val grants = user.mcpOAuth.grants()
        assertEquals(1, grants.size, "Grants: $grants")
        val grant = grants.first()
        assertEquals(clientName, grant.client.name)
        assertEquals(redirectUri, grant.redirectUri)
        assertEquals(account.id, grant.accountId)
        assertNotNull(grant.lastUsedAt, "Last use recorded by the call of /mcp")
        // ... and as an administrator sees it, in the account management
        assertEquals(listOf(grant.id), ontrack.mcpOAuth.grants(accountId = account.id).map { it.id })

        // Refresh: a new access token and a new refresh token
        val refreshed = server.refresh(clientId, tokens.refreshToken).tokens()
        assertNotEquals(tokens.refreshToken, refreshed.refreshToken, "Rotation")
        assertNotEquals(tokens.accessToken, refreshed.accessToken)
        assertMcpAccepted(refreshed.accessToken)

        // Replaying the rotated refresh token is refused, and revokes the whole grant
        val replay = server.refresh(clientId, tokens.refreshToken)
        assertEquals(400, replay.status, replay.text)
        assertEquals("invalid_grant", replay.error)
        assertMcpRefused(refreshed.accessToken)
        val afterReplay = server.refresh(clientId, refreshed.refreshToken)
        assertEquals("invalid_grant", afterReplay.error, afterReplay.text)
        assertTrue(user.mcpOAuth.grants().isEmpty(), "The grant is revoked")
    }

    @Test
    fun `Revoking an access token, a refresh token, a grant, all the grants of an account`() {
        val (account, user) = mcpUser()

        // The access token, through the revocation end point
        val (clientId, tokens) = connect(user)
        assertMcpAccepted(tokens.accessToken)
        assertEquals(200, server.revoke(clientId, tokens.accessToken, "access_token").status)
        assertMcpRefused(tokens.accessToken)
        // Unknown tokens are no error (RFC 7009)
        assertEquals(200, server.revoke(clientId, "ytat_unknown").status)

        // The refresh token, through the revocation end point: the grant goes with it
        assertEquals(200, server.revoke(clientId, tokens.refreshToken, "refresh_token").status)
        assertEquals("invalid_grant", server.refresh(clientId, tokens.refreshToken).error)
        assertTrue(user.mcpOAuth.grants().isEmpty(), "The grant is revoked with its refresh token")

        // One grant, by the user, through GraphQL
        val (_, tokens2) = connect(user)
        assertMcpAccepted(tokens2.accessToken)
        val grant = user.mcpOAuth.grants().single()
        assertEquals(1, user.mcpOAuth.revokeGrant(grant.id))
        assertMcpRefused(tokens2.accessToken)
        assertTrue(user.mcpOAuth.grants().isEmpty())

        // All the grants of the account, by an administrator
        val (_, tokens3) = connect(user)
        val (_, tokens4) = connect(user)
        assertEquals(2, ontrack.mcpOAuth.grants(accountId = account.id).size)
        assertEquals(2, ontrack.mcpOAuth.revokeGrants(accountId = account.id))
        assertMcpRefused(tokens3.accessToken)
        assertMcpRefused(tokens4.accessToken)
        assertTrue(ontrack.mcpOAuth.grants(accountId = account.id).isEmpty())
    }

    @Test
    fun `Deny sends the client an access_denied`() {
        val (_, user) = mcpUser()
        val clientId = register()
        val outcome = user.mcpOAuth.deny(authorization(clientId, MCPOAuthPKCE.generate(), state = "state-d"))
        assertEquals("access_denied", outcome.parameters["error"])
        assertEquals("state-d", outcome.parameters["state"])
        assertTrue(user.mcpOAuth.grants().isEmpty())
    }

    @Test
    fun `Requests which are never sent back to the client`() {
        val (_, user) = mcpUser()
        val clientId = register()
        val pkce = MCPOAuthPKCE.generate()

        // A redirect URI the client did not register
        user.mcpOAuth.check(authorization(clientId, pkce).copy(redirectUri = "https://attacker.invalid/callback")).let {
            assertNull(it.request)
            assertNull(assertNotNull(it.error).redirectUri, "Never redirected: ${it.error}")
        }
        // An unknown client
        user.mcpOAuth.check(authorization("unknown-client", pkce)).let {
            assertNull(it.request)
            assertNull(assertNotNull(it.error).redirectUri, "Never redirected: ${it.error}")
        }
        // A CIMD client whose document cannot be fetched
        user.mcpOAuth.check(authorization("https://cimd.invalid/client.json", pkce)).let {
            assertNull(it.request)
            assertNull(assertNotNull(it.error).redirectUri, "Never redirected: ${it.error}")
        }
        // An account without McpUse
        val other = ontrack.admin.createUser(email = email())
        val otherUser = ontrack.withToken(ACCProperties.getOrCreateToken(username = other.email))
        otherUser.mcpOAuth.check(authorization(clientId, pkce)).let {
            assertNull(it.request)
            assertNull(assertNotNull(it.error).redirectUri, "Never redirected: ${it.error}")
        }
    }

    @Test
    fun `PKCE is mandatory, S256 only`() {
        val (_, user) = mcpUser()
        val clientId = register()
        val pkce = MCPOAuthPKCE.generate()
        assertNotNull(
            user.mcpOAuth.check(authorization(clientId, pkce).copy(codeChallenge = null, codeChallengeMethod = null)).error,
            "No code challenge",
        )
        assertNotNull(
            user.mcpOAuth.check(
                authorization(clientId, pkce).copy(codeChallenge = pkce.verifier, codeChallengeMethod = "plain")
            ).error,
            "The plain method",
        )
        assertNotNull(
            user.mcpOAuth.check(authorization(clientId, pkce).copy(scope = "openid")).error,
            "Any other scope than mcp",
        )
    }

    @Test
    fun `X-Ontrack-Token still accepted on mcp`() {
        val (account, _) = mcpUser()
        val token = ACCProperties.getOrCreateToken(username = account.email)
        val response = server.mcp("tools/list", headers = mapOf("X-Ontrack-Token" to token))
        assertEquals(200, response.status, response.text)
        assertTrue(response.json.path("result").path("tools").size() > 0)
    }
}
