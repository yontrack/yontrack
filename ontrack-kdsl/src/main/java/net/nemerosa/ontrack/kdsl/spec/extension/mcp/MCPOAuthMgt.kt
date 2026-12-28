package net.nemerosa.ontrack.kdsl.spec.extension.mcp

import com.apollographql.apollo.api.Optional
import net.nemerosa.ontrack.kdsl.connector.Connected
import net.nemerosa.ontrack.kdsl.connector.Connector
import net.nemerosa.ontrack.kdsl.connector.graphql.GraphQLMissingDataException
import net.nemerosa.ontrack.kdsl.connector.graphql.convert
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.ApproveMCPOAuthAuthorizationMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.DenyMCPOAuthAuthorizationMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.MCPOAuthAuthorizationCheckQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.MCPOAuthGrantsQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.RevokeMCPOAuthGrantMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.RevokeMCPOAuthGrantsMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.fragment.MCPOAuthAuthorizationErrorFragment
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.fragment.MCPOAuthClientFragment
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.MCPOAuthAuthorizationInput
import net.nemerosa.ontrack.kdsl.connector.graphqlConnector
import net.nemerosa.ontrack.kdsl.spec.Ontrack
import java.time.LocalDateTime

/**
 * The OAuth authorization server of the MCP server (#2314), as the connected user sees it through
 * GraphQL: what the consent page at `/oauth/authorize` asks and approves, and the authorized clients
 * (grants) of an account.
 *
 * The machine end points - metadata, registration, token, revocation - are in [MCPOAuthServer].
 *
 * Internal to the tests and the demo seed: the KDSL is no public API (ADR 0018).
 */
class MCPOAuthMgt(connector: Connector) : Connected(connector) {

    /**
     * Validates an authorization request for the connected user, as the consent page does.
     */
    fun check(request: MCPOAuthAuthorization): MCPOAuthAuthorizationCheck =
        graphqlConnector.query(MCPOAuthAuthorizationCheckQuery(request.toInput()))
            ?.mcpOAuthAuthorizationCheck
            ?.let { check ->
                MCPOAuthAuthorizationCheck(
                    request = check.request?.let {
                        MCPOAuthAuthorizationRequest(
                            client = it.client.mCPOAuthClientFragment.toClient(),
                            redirectUri = it.redirectUri,
                            redirectHost = it.redirectHost,
                            scope = it.scope,
                            resource = it.resource,
                            alreadyGranted = it.alreadyGranted,
                        )
                    },
                    error = check.error?.mCPOAuthAuthorizationErrorFragment?.toError(),
                )
            }
            ?: throw GraphQLMissingDataException("Did not get back the check of the authorization request")

    /**
     * Approves an authorization request as the connected user - the Approve button of the consent
     * page: creates or reuses the grant, and an authorization code.
     *
     * @return Where the browser is sent - the redirect URI with `code` and `state` - or the error
     */
    fun approve(request: MCPOAuthAuthorization): MCPOAuthAuthorizationOutcome =
        graphqlConnector.mutate(ApproveMCPOAuthAuthorizationMutation(request.toInput())) {
            it?.approveMCPOAuthAuthorization?.payloadInterfaceUserErrors?.convert()
        }?.approveMCPOAuthAuthorization?.let {
            MCPOAuthAuthorizationOutcome(
                redirectUri = it.redirectUri,
                error = it.error?.mCPOAuthAuthorizationErrorFragment?.toError(),
            )
        } ?: throw GraphQLMissingDataException("Did not get back the approval of the authorization request")

    /**
     * Denies an authorization request as the connected user - the Deny button of the consent page.
     *
     * @return Where the browser is sent - the redirect URI with `error=access_denied` - or the error
     */
    fun deny(request: MCPOAuthAuthorization): MCPOAuthAuthorizationOutcome =
        graphqlConnector.mutate(DenyMCPOAuthAuthorizationMutation(request.toInput())) {
            it?.denyMCPOAuthAuthorization?.payloadInterfaceUserErrors?.convert()
        }?.denyMCPOAuthAuthorization?.let {
            MCPOAuthAuthorizationOutcome(
                redirectUri = it.redirectUri,
                error = it.error?.mCPOAuthAuthorizationErrorFragment?.toError(),
            )
        } ?: throw GraphQLMissingDataException("Did not get back the denial of the authorization request")

    /**
     * Live grants of the connected user, or of the account [accountId] for an administrator.
     */
    fun grants(accountId: Int? = null): List<MCPOAuthGrant> =
        graphqlConnector.query(MCPOAuthGrantsQuery(Optional.presentIfNotNull(accountId)))
            ?.mcpOAuthGrants
            ?.map { item ->
                val grant = item.mCPOAuthGrantFragment
                MCPOAuthGrant(
                    id = grant.id,
                    client = grant.client.mCPOAuthClientFragment.toClient(),
                    redirectUri = grant.redirectUri,
                    accountId = grant.account.id.toInt(),
                    accountEmail = grant.account.email,
                    createdAt = grant.createdAt,
                    lastUsedAt = grant.lastUsedAt,
                )
            }
            ?: emptyList()

    /**
     * Revokes one grant, with all its tokens.
     *
     * @return Number of grants revoked
     */
    fun revokeGrant(id: String): Int =
        graphqlConnector.mutate(RevokeMCPOAuthGrantMutation(id)) {
            it?.revokeMCPOAuthGrant?.payloadInterfaceUserErrors?.convert()
        }?.revokeMCPOAuthGrant?.count ?: 0

    /**
     * Revokes all the grants of an account - the connected user when [accountId] is null.
     *
     * @return Number of grants revoked
     */
    fun revokeGrants(accountId: Int? = null): Int =
        graphqlConnector.mutate(RevokeMCPOAuthGrantsMutation(Optional.presentIfNotNull(accountId))) {
            it?.revokeMCPOAuthGrants?.payloadInterfaceUserErrors?.convert()
        }?.revokeMCPOAuthGrants?.count ?: 0

    private fun MCPOAuthAuthorization.toInput() = MCPOAuthAuthorizationInput(
        clientId = clientId,
        redirectUri = redirectUri,
        responseType = responseType,
        codeChallenge = Optional.presentIfNotNull(codeChallenge),
        codeChallengeMethod = Optional.presentIfNotNull(codeChallengeMethod),
        scope = Optional.presentIfNotNull(scope),
        resource = Optional.presentIfNotNull(resource),
        state = Optional.presentIfNotNull(state),
    )

    private fun MCPOAuthClientFragment.toClient() = MCPOAuthClient(
        clientId = clientId,
        kind = kind.rawValue,
        name = name,
        clientUri = clientUri,
        logoUri = logoUri,
    )

    private fun MCPOAuthAuthorizationErrorFragment.toError() = MCPOAuthAuthorizationError(
        code = code,
        description = description,
        redirectUri = redirectUri,
    )
}

/**
 * The OAuth authorization server of the MCP server, through GraphQL, as the connected user.
 */
val Ontrack.mcpOAuth: MCPOAuthMgt get() = MCPOAuthMgt(connector)

/**
 * An authorization request, as `/oauth/authorize` receives it in its query string.
 */
data class MCPOAuthAuthorization(
    val clientId: String,
    val redirectUri: String,
    val responseType: String = "code",
    val codeChallenge: String? = null,
    val codeChallengeMethod: String? = "S256",
    val scope: String? = "mcp",
    val resource: String? = null,
    val state: String? = null,
)

/**
 * @property kind `CIMD` or `DCR`
 */
data class MCPOAuthClient(
    val clientId: String,
    val kind: String,
    val name: String,
    val clientUri: String?,
    val logoUri: String?,
)

data class MCPOAuthAuthorizationError(
    val code: String,
    val description: String,
    val redirectUri: String?,
)

data class MCPOAuthAuthorizationRequest(
    val client: MCPOAuthClient,
    val redirectUri: String,
    val redirectHost: String,
    val scope: String,
    val resource: String,
    val alreadyGranted: Boolean,
)

/**
 * Exactly one of [request] and [error]
 */
data class MCPOAuthAuthorizationCheck(
    val request: MCPOAuthAuthorizationRequest?,
    val error: MCPOAuthAuthorizationError?,
)

/**
 * Outcome of an approval or a denial.
 *
 * @property redirectUri Where to send the browser
 * @property error Error which must not be sent to the client
 */
data class MCPOAuthAuthorizationOutcome(
    val redirectUri: String?,
    val error: MCPOAuthAuthorizationError?,
) {
    /**
     * Query parameters of the [redirectUri], decoded
     */
    val parameters: Map<String, String>
        get() = redirectUri?.substringAfter('?', "")
            ?.split('&')
            ?.filter { it.isNotBlank() }
            ?.associate {
                java.net.URLDecoder.decode(it.substringBefore('='), Charsets.UTF_8) to
                        java.net.URLDecoder.decode(it.substringAfter('=', ""), Charsets.UTF_8)
            }
            ?: emptyMap()

    /**
     * The authorization code the redirect URI carries
     */
    val code: String
        get() = parameters["code"]
            ?: error("No authorization code in the outcome: redirectUri=$redirectUri, error=$error")
}

/**
 * Client authorized by an account to use the MCP server as them.
 */
data class MCPOAuthGrant(
    val id: String,
    val client: MCPOAuthClient,
    val redirectUri: String,
    val accountId: Int,
    val accountEmail: String,
    val createdAt: LocalDateTime,
    val lastUsedAt: LocalDateTime?,
)
