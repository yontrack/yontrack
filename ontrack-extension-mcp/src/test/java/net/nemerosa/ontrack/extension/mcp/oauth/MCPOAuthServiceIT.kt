package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.extension.mcp.MCPConfigProperties
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.AgentTestSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.ActorVia
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import tools.jackson.databind.JsonNode
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The authorization server of the MCP clients (#2314), through its service and the GraphQL of the
 * consent page: registration, authorization, code, tokens, rotation, revocation, grants, purge. The
 * HTTP endpoints and `/mcp` itself are tested in `ontrack-ui` (`MCPOAuthHttpIT`).
 */
@TestPropertySource(properties = ["ontrack.config.extension.mcp.enabled=true"])
class MCPOAuthServiceIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var mcpOAuthService: MCPOAuthService

    @Autowired
    private lateinit var repository: MCPOAuthRepository

    @Autowired
    private lateinit var authenticator: MCPOAuthAccessTokenAuthenticator

    @Autowired
    private lateinit var agentTestSupport: AgentTestSupport

    @Autowired
    private lateinit var mcpConfigProperties: MCPConfigProperties

    private val redirectUri = "https://client.example.com/callback"
    private val verifier = "v".repeat(20) + uid("") + "x".repeat(30)
    private val challenge = MCPOAuthTokens.s256Challenge(verifier)
    private val base = "https://yontrack.example.com"
    private val resource = "$base/mcp"

    private fun mcpAccount(mcp: Boolean = true, role: String = Roles.GLOBAL_READ_ONLY): Account = asAdmin {
        doCreateAccountWithGlobalRole(role).also { account ->
            if (mcp) {
                accountService.saveGlobalPermission(
                    PermissionTargetType.ACCOUNT,
                    account.id(),
                    PermissionInput(AIRoleContributor.AI_ASSISTANT_USER),
                )
            }
        }
    }

    private fun register(name: String = "Test client", redirectUris: List<String> = listOf(redirectUri)): MCPOAuthClient =
        mcpOAuthService.register(
            mapOf("client_name" to name, "redirect_uris" to redirectUris).asJson()
        )

    private fun input(
        client: MCPOAuthClient,
        redirect: String = redirectUri,
        scope: String? = null,
        method: String? = "S256",
        state: String? = "s-1",
    ) = mapOf(
        "clientId" to client.clientId,
        "redirectUri" to redirect,
        "responseType" to "code",
        "codeChallenge" to challenge,
        "codeChallengeMethod" to method,
        "scope" to scope,
        "resource" to resource,
        "state" to state,
    )

    private fun check(input: Map<String, Any?>): JsonNode =
        run(
            """
                query(${'$'}input: MCPOAuthAuthorizationInput!) {
                    mcpOAuthAuthorizationCheck(input: ${'$'}input) {
                        request { client { clientId kind name } redirectUri redirectHost scope resource alreadyGranted }
                        error { code description redirectUri }
                    }
                }
            """,
            mapOf("input" to input),
        ).path("mcpOAuthAuthorizationCheck")

    private fun approve(input: Map<String, Any?>): JsonNode =
        run(
            """
                mutation(${'$'}input: MCPOAuthAuthorizationInput!) {
                    approveMCPOAuthAuthorization(input: ${'$'}input) {
                        errors { message }
                        redirectUri
                        error { code description redirectUri }
                    }
                }
            """,
            mapOf("input" to input),
        ).path("approveMCPOAuthAuthorization")

    private fun codeOf(redirect: String): String =
        URI(redirect).rawQuery.split('&').first { it.startsWith("code=") }.removePrefix("code=")

    private fun exchange(client: MCPOAuthClient, code: String, codeVerifier: String = verifier) =
        mcpOAuthService.token(
            mapOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to redirectUri,
                "client_id" to client.clientId,
                "code_verifier" to codeVerifier,
                "resource" to resource,
            ),
            base,
        )

    private fun refresh(client: MCPOAuthClient, refreshToken: String) =
        mcpOAuthService.token(
            mapOf(
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken,
                "client_id" to client.clientId,
            ),
            base,
        )

    /**
     * Authorizes a client as an account, and exchanges the code for tokens
     */
    private fun authorize(account: Account, client: MCPOAuthClient = register()): Pair<MCPOAuthClient, MCPOAuthTokenResponse> {
        val redirect = asFixedAccount(account).call { approve(input(client)) }.path("redirectUri").asString()
        return client to exchange(client, codeOf(redirect))
    }

    private fun authenticates(token: String, path: String = "/mcp"): Boolean =
        AnonymousCall().call { authenticator.authenticate(token, path) }

    @Test
    fun `The authorization server is available`() {
        val available = asFixedAccount(mcpAccount()).call { run("{ mcpOAuthAvailable }").path("mcpOAuthAvailable") }
        assertTrue(available.asBoolean())
    }

    // Authorization

    @Test
    fun `A valid request describes the client and the redirect host`() {
        val account = mcpAccount()
        val client = register()
        val check = asFixedAccount(account).call { check(input(client)) }
        assertTrue(check.path("error").isNull, check.toString())
        val request = check.path("request")
        assertEquals(client.clientId, request.path("client").path("clientId").asString())
        assertEquals("DCR", request.path("client").path("kind").asString())
        assertEquals("Test client", request.path("client").path("name").asString())
        assertEquals("client.example.com", request.path("redirectHost").asString())
        assertEquals("mcp", request.path("scope").asString())
        assertEquals(resource, request.path("resource").asString())
        assertFalse(request.path("alreadyGranted").asBoolean())
    }

    @Test
    fun `Errors never sent to the client`() {
        val client = register()
        val account = mcpAccount()
        fun assertLocal(check: JsonNode, code: String) {
            assertTrue(check.path("request").isNull, check.toString())
            assertEquals(code, check.path("error").path("code").asString(), check.toString())
            assertTrue(check.path("error").path("redirectUri").isNull, check.toString())
        }
        // Without McpUse
        assertLocal(asFixedAccount(mcpAccount(mcp = false)).call { check(input(client)) }, "access_denied")
        // An agent
        val agent = agentTestSupport.registerAgent(owner = account)
        assertLocal(asFixedAccount(agent.account).call { check(input(client)) }, "access_denied")
        // Unknown client
        assertLocal(
            asFixedAccount(account).call { check(input(client).plus("clientId" to "unknown")) },
            "invalid_client",
        )
        // Unregistered redirect URI
        assertLocal(
            asFixedAccount(account).call { check(input(client, redirect = "https://evil.example.com/callback")) },
            "invalid_request",
        )
    }

    @Test
    fun `Errors sent back to the client`() {
        val client = register()
        val account = mcpAccount()
        listOf(
            input(client, scope = "admin") to "invalid_scope",
            input(client, method = "plain") to "invalid_request",
            input(client, method = null) to "invalid_request",
            input(client).plus("codeChallenge" to null) to "invalid_request",
            input(client).plus("responseType" to "token") to "unsupported_response_type",
            input(client).plus("resource" to "https://yontrack.example.com/graphql") to "invalid_target",
        ).forEach { (input, code) ->
            val error = asFixedAccount(account).call { check(input) }.path("error")
            assertEquals(code, error.path("code").asString(), input.toString())
            val redirect = error.path("redirectUri").asString()
            assertTrue(redirect.startsWith("$redirectUri?error=$code"), redirect)
            assertTrue(redirect.endsWith("&state=s-1"), redirect)
        }
        // The scope mcp is accepted
        assertTrue(asFixedAccount(account).call { check(input(client, scope = "mcp")) }.path("error").isNull)
    }

    @Test
    fun `Approval gives a code and the state, denial an access_denied`() {
        val account = mcpAccount()
        val client = register()
        val approved = asFixedAccount(account).call { approve(input(client)) }
        assertTrue(approved.path("error").isNull)
        val redirect = approved.path("redirectUri").asString()
        assertTrue(redirect.startsWith("$redirectUri?code=ytac_"), redirect)
        assertTrue(redirect.endsWith("&state=s-1"), redirect)
        val denied = asFixedAccount(account).call {
            run(
                """
                    mutation(${'$'}input: MCPOAuthAuthorizationInput!) {
                        denyMCPOAuthAuthorization(input: ${'$'}input) { redirectUri error { code } }
                    }
                """,
                mapOf("input" to input(client)),
            ).path("denyMCPOAuthAuthorization")
        }
        assertEquals("$redirectUri?error=access_denied&error_description=The+user+denied+the+authorization&state=s-1", denied.path("redirectUri").asString())
    }

    @Test
    fun `The approval of a user without McpUse is an error kept on the page`() {
        val client = register()
        val approved = asFixedAccount(mcpAccount(mcp = false)).call { approve(input(client)) }
        assertTrue(approved.path("redirectUri").isNull)
        assertEquals("access_denied", approved.path("error").path("code").asString())
        assertTrue(approved.path("error").path("redirectUri").isNull)
    }

    @Test
    fun `A live grant skips the consent, and a new approval gives a fresh code`() {
        val account = mcpAccount()
        val (client, _) = authorize(account)
        assertTrue(asFixedAccount(account).call { check(input(client)) }.path("request").path("alreadyGranted").asBoolean())
        val first = asFixedAccount(account).call { approve(input(client)) }.path("redirectUri").asString()
        val second = asFixedAccount(account).call { approve(input(client)) }.path("redirectUri").asString()
        assertNotEquals(codeOf(first), codeOf(second))
        // Still one grant
        assertEquals(1, asFixedAccount(account).call { mcpOAuthService.getGrants(null) }.size)
    }

    // Tokens

    @Test
    fun `The code is exchanged once, with the right verifier only`() {
        val account = mcpAccount()
        val client = register()
        val redirect = asFixedAccount(account).call { approve(input(client)) }.path("redirectUri").asString()
        val code = codeOf(redirect)
        val error = assertThrows<MCPOAuthException> { exchange(client, code, "w".repeat(50)) }
        assertEquals("invalid_grant", error.error)
        // The code is consumed
        assertEquals("invalid_grant", assertThrows<MCPOAuthException> { exchange(client, code) }.error)
    }

    @Test
    fun `The code exchange gives the tokens, the access token authenticates on the MCP server`() {
        val account = mcpAccount()
        val (_, tokens) = authorize(account)
        assertTrue(tokens.accessToken.startsWith("ytat_"))
        assertTrue(tokens.refreshToken.startsWith("ytrt_"))
        assertEquals(3600, tokens.expiresIn)
        assertEquals("mcp", tokens.scope)
        // Stored as hashes only
        assertNull(repository.findToken(tokens.accessToken))
        assertNotNull(repository.findToken(MCPOAuthTokens.hash(tokens.accessToken)))
        // Authenticates as the account, through OAuth
        val actor = AnonymousCall().call {
            assertTrue(authenticator.authenticate(tokens.accessToken, "/mcp"))
            securityService.currentActor
        }
        assertEquals(account.email, actor?.account)
        assertEquals(ActorVia.OAUTH, actor?.via)
        assertEquals("Test client", actor?.tokenName)
        // Not on another resource, nor with the refresh token
        assertFalse(authenticates(tokens.accessToken, "/graphql"))
        assertFalse(authenticates(tokens.refreshToken))
        assertFalse(authenticates("ytat_garbage"))
        // The last use is recorded
        val grant = asFixedAccount(account).call { mcpOAuthService.getGrants(null) }.single()
        assertNotNull(grant.grant.lastUsed)
    }

    @Test
    fun `A wrong client or redirect URI is refused at the exchange`() {
        val account = mcpAccount()
        val client = register()
        val other = register()
        val code1 = codeOf(asFixedAccount(account).call { approve(input(client)) }.path("redirectUri").asString())
        assertEquals("invalid_grant", assertThrows<MCPOAuthException> { exchange(other, code1) }.error)
        val code2 = codeOf(asFixedAccount(account).call { approve(input(client)) }.path("redirectUri").asString())
        assertEquals(
            "invalid_grant",
            assertThrows<MCPOAuthException> {
                mcpOAuthService.token(
                    mapOf(
                        "grant_type" to "authorization_code",
                        "code" to code2,
                        "redirect_uri" to "https://client.example.com/other",
                        "client_id" to client.clientId,
                        "code_verifier" to verifier,
                    ),
                    base,
                )
            }.error,
        )
        assertEquals(
            "unsupported_grant_type",
            assertThrows<MCPOAuthException> { mcpOAuthService.token(mapOf("grant_type" to "password"), base) }.error,
        )
    }

    @Test
    fun `Refresh rotates the refresh token, a replay revokes the grant`() {
        val account = mcpAccount()
        val (client, tokens) = authorize(account)
        val refreshed = refresh(client, tokens.refreshToken)
        assertNotEquals(tokens.refreshToken, refreshed.refreshToken)
        assertTrue(authenticates(refreshed.accessToken))
        // Replay of the rotated token
        assertEquals("invalid_grant", assertThrows<MCPOAuthException> { refresh(client, tokens.refreshToken) }.error)
        // The whole grant is revoked
        assertFalse(authenticates(refreshed.accessToken))
        assertFalse(authenticates(tokens.accessToken))
        assertEquals("invalid_grant", assertThrows<MCPOAuthException> { refresh(client, refreshed.refreshToken) }.error)
        assertTrue(asFixedAccount(account).call { mcpOAuthService.getGrants(null) }.isEmpty())
    }

    @Test
    fun `Revocation of an access token, of a refresh token`() {
        val account = mcpAccount()
        val (client, tokens) = authorize(account)
        // Another client's revocation is ignored
        mcpOAuthService.revoke(tokens.accessToken, "other")
        assertTrue(authenticates(tokens.accessToken))
        mcpOAuthService.revoke(tokens.accessToken, client.clientId)
        assertFalse(authenticates(tokens.accessToken))
        // The refresh token still works, until revoked with its grant
        val refreshed = refresh(client, tokens.refreshToken)
        mcpOAuthService.revoke(refreshed.refreshToken, client.clientId)
        assertFalse(authenticates(refreshed.accessToken))
        assertTrue(asFixedAccount(account).call { mcpOAuthService.getGrants(null) }.isEmpty())
        // Unknown tokens are ignored
        mcpOAuthService.revoke("garbage", null)
    }

    @Test
    fun `Disabling the registrations cuts the registered clients off at once`() {
        val account = mcpAccount()
        val (client, tokens) = authorize(account)
        val code = codeOf(asFixedAccount(account).call { approve(input(client)) }.path("redirectUri").asString())
        mcpConfigProperties.oauth.dcr.enabled = false
        try {
            assertFalse(authenticates(tokens.accessToken))
            assertEquals("invalid_grant", assertThrows<MCPOAuthException> { refresh(client, tokens.refreshToken) }.error)
            assertEquals("invalid_grant", assertThrows<MCPOAuthException> { exchange(client, code) }.error)
            assertEquals("invalid_client", asFixedAccount(account).call { check(input(client)) }.path("error").path("code").asString())
        } finally {
            mcpConfigProperties.oauth.dcr.enabled = true
        }
        // Enabled again, the grant is still there
        assertTrue(authenticates(tokens.accessToken))
        assertTrue(refresh(client, tokens.refreshToken).accessToken.startsWith("ytat_"))
    }

    // Grants

    @Test
    fun `A grant created by a concurrent approval is reused`() {
        val account = mcpAccount()
        val client = register()
        val now = Time.now()
        fun grant(id: String) = MCPOAuthGrant(
            id = id,
            accountId = account.id(),
            clientId = client.clientId,
            redirectUri = redirectUri,
            created = now,
            lastUsed = null,
            expires = now.plusDays(30),
            revoked = null,
        )
        val first = repository.createGrant(grant(uid("g1-")))
        val second = repository.createGrant(grant(uid("g2-")))
        assertEquals(first.id, second.id)
        assertEquals(first.id, repository.findLiveGrant(account.id(), client.clientId, now)?.id)
        // An expired grant is replaced
        val expiredClient = register()
        val expired = repository.createGrant(grant(uid("g3-")).copy(clientId = expiredClient.clientId, expires = now.minusDays(1)))
        val renewed = repository.createGrant(grant(uid("g4-")).copy(clientId = expiredClient.clientId))
        assertNotEquals(expired.id, renewed.id)
        assertNotNull(repository.findGrant(expired.id)?.revoked)
    }

    private fun grants(accountId: Int? = null): JsonNode =
        run(
            """
                query(${'$'}accountId: Int) {
                    mcpOAuthGrants(accountId: ${'$'}accountId) {
                        id client { clientId name kind } redirectUri account { email } createdAt lastUsedAt
                    }
                }
            """,
            mapOf("accountId" to accountId),
        ).path("mcpOAuthGrants")

    @Test
    fun `The grants of the current user, revoked through GraphQL`() {
        val account = mcpAccount()
        val (client, tokens) = authorize(account)
        val list = asFixedAccount(account).call { grants() }
        assertEquals(1, list.size())
        val grant = list.path(0)
        assertEquals(client.clientId, grant.path("client").path("clientId").asString())
        assertEquals(account.email, grant.path("account").path("email").asString())
        assertEquals(redirectUri, grant.path("redirectUri").asString())
        assertTrue(grant.path("createdAt").asString().isNotBlank())
        assertTrue(grant.path("lastUsedAt").isNull)
        // Another user does not see it, nor revoke it
        val other = mcpAccount()
        assertEquals(0, asFixedAccount(other).call { grants() }.size())
        val refused = asFixedAccount(other).call {
            run(
                """mutation(${'$'}id: String!) { revokeMCPOAuthGrant(input: {id: ${'$'}id}) { errors { message } count } }""",
                mapOf("id" to grant.path("id").asString()),
            ).path("revokeMCPOAuthGrant")
        }
        assertEquals("Authorized client not found: ${grant.path("id").asString()}", refused.path("errors").path(0).path("message").asString())
        assertTrue(authenticates(tokens.accessToken))
        // The account revokes it
        val revoked = asFixedAccount(account).call {
            run(
                """mutation(${'$'}id: String!) { revokeMCPOAuthGrant(input: {id: ${'$'}id}) { errors { message } count } }""",
                mapOf("id" to grant.path("id").asString()),
            ).path("revokeMCPOAuthGrant")
        }
        assertEquals(1, revoked.path("count").asInt())
        assertFalse(authenticates(tokens.accessToken))
        assertEquals(0, asFixedAccount(account).call { grants() }.size())
    }

    @Test
    fun `An administrator lists and revokes all the grants of an account`() {
        val account = mcpAccount()
        val (_, t1) = authorize(account)
        val (_, t2) = authorize(account)
        assertEquals(2, asAdmin { grants(account.id()) }.size())
        val revoked = asAdmin {
            run(
                """mutation(${'$'}accountId: Int) { revokeMCPOAuthGrants(input: {accountId: ${'$'}accountId}) { errors { message } count } }""",
                mapOf("accountId" to account.id()),
            ).path("revokeMCPOAuthGrants")
        }
        assertEquals(2, revoked.path("count").asInt())
        assertFalse(authenticates(t1.accessToken))
        assertFalse(authenticates(t2.accessToken))
    }

    @Test
    fun `A user cannot list the grants of another account`() {
        val account = mcpAccount()
        val other = mcpAccount()
        assertThrows<Exception> {
            asFixedAccount(other).call { mcpOAuthService.getGrants(account.id()) }
        }
    }

    @Test
    fun `Deleting the account deletes its grants and tokens`() {
        val account = mcpAccount()
        val (_, tokens) = authorize(account)
        val hash = MCPOAuthTokens.hash(tokens.accessToken)
        assertNotNull(repository.findToken(hash))
        asAdmin { accountService.deleteAccount(account.id) }
        assertNull(repository.findToken(hash))
        assertFalse(authenticates(tokens.accessToken))
    }

    // Purge

    @Test
    fun `The purge deletes the unused and orphan registrations, the expired codes and tokens`() {
        val now = Time.now()
        val unused = MCPOAuthClient(
            clientId = uid("unused-"),
            kind = MCPOAuthClientKind.DCR,
            clientName = null,
            clientUri = null,
            logoUri = null,
            redirectUris = listOf(redirectUri),
            created = now.minusDays(2),
        )
        repository.createClient(unused)
        val recent = register()
        // A registration which completed an authorization stays
        val account = mcpAccount()
        val (used, tokens) = authorize(account)
        // A registration authorized long ago without any grant left is deleted, one with a grant stays
        val oldUsed = unused.copy(clientId = uid("old-used-"), firstAuthorized = now.minusDays(2))
        repository.createClient(oldUsed)
        val oldGranted = unused.copy(clientId = uid("old-granted-"), firstAuthorized = now.minusDays(2))
        repository.createClient(oldGranted)
        repository.createGrant(
            MCPOAuthGrant(
                id = uid("grant-"),
                accountId = account.id(),
                clientId = oldGranted.clientId,
                redirectUri = redirectUri,
                created = now.minusDays(2),
                lastUsed = null,
                expires = now.plusDays(28),
                revoked = null,
            )
        )
        // An expired code
        val code = codeOf(asFixedAccount(account).call { approve(input(used)) }.path("redirectUri").asString())
        val grantId = asFixedAccount(account).call { mcpOAuthService.getGrants(null) }
            .single { it.client.clientId == used.clientId }.grant.id
        repository.createCode(
            MCPOAuthCode(
                hash = MCPOAuthTokens.hash("ytac_expired"),
                grantId = grantId,
                clientId = used.clientId,
                redirectUri = redirectUri,
                codeChallenge = challenge,
                resource = null,
                created = now.minusMinutes(10),
                expires = now.minusMinutes(9),
            )
        )
        // An expired access token
        repository.createToken(
            hash = MCPOAuthTokens.hash("ytat_expired"),
            grantId = grantId,
            kind = MCPOAuthTokenKind.ACCESS,
            resource = resource,
            created = now.minusHours(2),
            expires = now.minusHours(1),
        )

        assertTrue(mcpOAuthService.purge() >= 4)

        assertNull(repository.findClient(unused.clientId))
        assertNotNull(repository.findClient(recent.clientId))
        assertNotNull(repository.findClient(used.clientId))
        assertNull(repository.findClient(oldUsed.clientId))
        assertNotNull(repository.findClient(oldGranted.clientId))
        assertNull(repository.consumeCode(MCPOAuthTokens.hash("ytac_expired")))
        assertNull(repository.findToken(MCPOAuthTokens.hash("ytat_expired")))
        // The live ones stay
        assertTrue(authenticates(tokens.accessToken))
        assertTrue(exchange(used, code).accessToken.startsWith("ytat_"))
    }

    @Test
    fun `Registration validates the redirect URIs`() {
        assertEquals(
            "invalid_redirect_uri",
            assertThrows<MCPOAuthException> { register(redirectUris = listOf("http://evil.example.com/cb")) }.error,
        )
        val loopback = register(redirectUris = listOf("http://127.0.0.1:33418/callback"))
        assertEquals(listOf("http://127.0.0.1:33418/callback"), loopback.redirectUris)
    }
}
