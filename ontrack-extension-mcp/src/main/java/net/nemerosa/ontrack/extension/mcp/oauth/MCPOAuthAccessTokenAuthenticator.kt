package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.model.security.AccountKind
import net.nemerosa.ontrack.model.security.AccountService
import net.nemerosa.ontrack.model.security.Actor
import net.nemerosa.ontrack.model.security.ActorVia
import net.nemerosa.ontrack.model.security.AuthenticationUserService
import net.nemerosa.ontrack.model.security.OAuthAccessTokenAuthenticator
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.ID
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Authenticates a call to the MCP server with an access token Yontrack issued (#2314): as the
 * account of its grant, through [ActorVia.OAUTH], the name of the client as the name of the token.
 *
 * The token must be a live access token, of a live grant, bound to the resource called; the account
 * must be a person, and the kind of its client still accepted (`cimd.enabled`, `dcr.enabled`).
 * Every call still checks `McpUse`, the write mode and its ceiling, as for any other caller. The use of the grant is written at most every [LAST_USED_PERIOD], compared with
 * the value in the database - whatever replica wrote it.
 */
@Component
class MCPOAuthAccessTokenAuthenticator(
    private val repository: MCPOAuthRepository,
    private val mcpOAuthService: MCPOAuthService,
    private val accountService: AccountService,
    private val securityService: SecurityService,
    private val authenticationUserService: AuthenticationUserService,
) : OAuthAccessTokenAuthenticator {

    override fun authenticate(token: String, resourcePath: String): Boolean {
        if (!token.startsWith(MCPOAuthTokens.ACCESS_TOKEN_PREFIX)) return false
        val now = Time.now()
        val record = repository.findToken(MCPOAuthTokens.hash(token)) ?: return false
        if (record.kind != MCPOAuthTokenKind.ACCESS) return false
        if (record.expires <= now) return false
        val grant = record.grant
        if (grant.revoked != null || grant.expires <= now) return false
        if (!mcpOAuthService.isClientKindEnabled(record.clientKind)) return false
        val path = MCPOAuthServiceImpl.pathOf(record.resource)?.trimEnd('/') ?: return false
        if (!path.endsWith(resourcePath.trimEnd('/'))) return false
        val account = try {
            securityService.asAdmin { accountService.getAccount(ID.of(grant.accountId)) }
        } catch (_: Exception) {
            return false
        }
        if (account.kind != AccountKind.HUMAN) return false
        repository.touchGrant(grant.id, now, now.minus(LAST_USED_PERIOD))
        authenticationUserService.asUser(
            account = account,
            actor = Actor(
                account = account.email,
                via = ActorVia.OAUTH,
                tokenName = record.clientName,
            ),
        )
        return true
    }

    companion object {
        /** Longest time between two writes of the last use of a grant */
        val LAST_USED_PERIOD: Duration = Duration.ofMinutes(5)
    }
}
