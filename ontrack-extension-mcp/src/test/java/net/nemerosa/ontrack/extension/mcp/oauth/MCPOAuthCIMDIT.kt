package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.extension.ai.security.AIRoleContributor
import net.nemerosa.ontrack.extension.mcp.MCPConfigProperties
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.PermissionInput
import net.nemerosa.ontrack.model.security.PermissionTargetType
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The clients identified by a metadata document (CIMD, #2314), outside any test transaction, as in
 * production: the fetch holds no connection, concurrent approvals share one grant, and disabling
 * the documents cuts their clients off. The documents are served by [TestMCPOAuthCIMDFetcher].
 */
@TestPropertySource(properties = ["ontrack.config.extension.mcp.enabled=true"])
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MCPOAuthCIMDIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var mcpOAuthService: MCPOAuthService

    @Autowired
    private lateinit var authenticator: MCPOAuthAccessTokenAuthenticator

    @Autowired
    private lateinit var fetcher: TestMCPOAuthCIMDFetcher

    @Autowired
    private lateinit var mcpConfigProperties: MCPConfigProperties

    private val redirectUri = "https://client.example.com/callback"
    private val verifier = "v".repeat(20) + uid("") + "x".repeat(30)
    private val challenge = MCPOAuthTokens.s256Challenge(verifier)
    private val base = "https://yontrack.example.com"

    private fun mcpAccount(): Account = asAdmin {
        doCreateAccountWithGlobalRole(Roles.GLOBAL_READ_ONLY).also { account ->
            accountService.saveGlobalPermission(
                PermissionTargetType.ACCOUNT,
                account.id(),
                PermissionInput(AIRoleContributor.AI_ASSISTANT_USER),
            )
        }
    }

    private fun document(): String {
        val url = "https://${uid("client-")}.example.com/oauth/metadata.json"
        fetcher.serve(
            url,
            mapOf("client_id" to url, "client_name" to "Document client", "redirect_uris" to listOf(redirectUri))
                .asJson().toString(),
        )
        return url
    }

    private fun input(clientId: String) = MCPOAuthAuthorizationRequestInput(
        clientId = clientId,
        redirectUri = redirectUri,
        responseType = "code",
        codeChallenge = challenge,
        codeChallengeMethod = "S256",
        state = "s",
    )

    private fun approve(account: Account, clientId: String): String {
        val outcome = asFixedAccount(account).call { mcpOAuthService.approveAuthorization(input(clientId)) }
        val redirect = outcome.redirectUri ?: error("No redirect: ${outcome.error}")
        return URI(redirect).rawQuery.split('&').first { it.startsWith("code=") }.removePrefix("code=")
    }

    private fun exchange(clientId: String, code: String) =
        mcpOAuthService.token(
            mapOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to redirectUri,
                "client_id" to clientId,
                "code_verifier" to verifier,
            ),
            base,
        )

    private fun authenticates(token: String): Boolean =
        AnonymousCall().call { authenticator.authenticate(token, "/mcp") }

    @Test
    fun `The document is fetched outside any transaction`() {
        val account = mcpAccount()
        val url = document()
        val check = asFixedAccount(account).call { mcpOAuthService.checkAuthorization(input(url)) }
        assertEquals("Document client", check.request?.client?.name, check.toString())
        val code = approve(account, url)
        assertTrue(exchange(url, code).accessToken.startsWith("ytat_"))
        val fetches = fetcher.fetches.filter { it.first == url }
        assertEquals(2, fetches.size, "Fetched for the check and for the approval")
        assertTrue(fetches.none { it.second }, "No fetch within a transaction")
    }

    @Test
    fun `Concurrent approvals share one grant`() {
        val account = mcpAccount()
        val url = document()
        val executor = Executors.newFixedThreadPool(4)
        try {
            val codes = executor.invokeAll((1..8).map { Callable { approve(account, url) } }).map { it.get() }
            assertEquals(8, codes.toSet().size)
            assertEquals(1, asFixedAccount(account).call { mcpOAuthService.getGrants(null) }.size)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `Disabling the documents cuts their clients off at once`() {
        val account = mcpAccount()
        val url = document()
        val tokens = exchange(url, approve(account, url))
        assertTrue(authenticates(tokens.accessToken))
        mcpConfigProperties.oauth.cimd.enabled = false
        try {
            assertFalse(authenticates(tokens.accessToken))
            val error = assertThrows<MCPOAuthException> {
                mcpOAuthService.token(
                    mapOf("grant_type" to "refresh_token", "refresh_token" to tokens.refreshToken, "client_id" to url),
                    base,
                )
            }
            assertEquals("invalid_grant", error.error)
        } finally {
            mcpConfigProperties.oauth.cimd.enabled = true
        }
        assertTrue(authenticates(tokens.accessToken))
    }
}
