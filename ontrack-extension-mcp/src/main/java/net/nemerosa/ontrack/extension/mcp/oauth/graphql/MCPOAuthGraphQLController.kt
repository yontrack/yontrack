package net.nemerosa.ontrack.extension.mcp.oauth.graphql

import net.nemerosa.ontrack.common.UserException
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthAuthorizationCheck
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthAuthorizationError
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthAuthorizationOutcome
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthAuthorizationRequestInput
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthService
import net.nemerosa.ontrack.graphql.payloads.PayloadInterface
import net.nemerosa.ontrack.graphql.payloads.PayloadUserError
import net.nemerosa.ontrack.graphql.payloads.toPayloadErrors
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller

/**
 * The authorization requests of the MCP clients, as the consent page of the UI validates, approves
 * and denies them, and the revocation of the grants (`extension-mcp.graphqls`, #2314). The list of
 * the grants is [GQLRootQueryMCPOAuthGrants].
 */
@Controller
class MCPOAuthGraphQLController(
    private val mcpOAuthService: MCPOAuthService,
) {

    @QueryMapping
    fun mcpOAuthAuthorizationCheck(@Argument input: MCPOAuthAuthorizationInput): MCPOAuthAuthorizationCheck =
        mcpOAuthService.checkAuthorization(input.toRequest())

    @QueryMapping
    fun mcpOAuthAvailable(): Boolean = mcpOAuthService.available

    @MutationMapping
    fun approveMCPOAuthAuthorization(@Argument input: MCPOAuthAuthorizationInput): MCPOAuthAuthorizationPayload =
        authorizationPayload { mcpOAuthService.approveAuthorization(input.toRequest()) }

    @MutationMapping
    fun denyMCPOAuthAuthorization(@Argument input: MCPOAuthAuthorizationInput): MCPOAuthAuthorizationPayload =
        authorizationPayload { mcpOAuthService.denyAuthorization(input.toRequest()) }

    @MutationMapping
    fun revokeMCPOAuthGrant(@Argument input: RevokeMCPOAuthGrantInput): RevokeMCPOAuthGrantsPayload =
        revokePayload { mcpOAuthService.revokeGrant(input.id) }

    @MutationMapping
    fun revokeMCPOAuthGrants(@Argument input: RevokeMCPOAuthGrantsInput): RevokeMCPOAuthGrantsPayload =
        revokePayload { mcpOAuthService.revokeGrants(input.accountId) }

    private fun authorizationPayload(code: () -> MCPOAuthAuthorizationOutcome): MCPOAuthAuthorizationPayload =
        try {
            val outcome = code()
            MCPOAuthAuthorizationPayload(redirectUri = outcome.redirectUri, error = outcome.error)
        } catch (any: UserException) {
            MCPOAuthAuthorizationPayload(any.toPayloadErrors())
        }

    private fun revokePayload(code: () -> Int): RevokeMCPOAuthGrantsPayload =
        try {
            RevokeMCPOAuthGrantsPayload(count = code())
        } catch (any: UserException) {
            RevokeMCPOAuthGrantsPayload(any.toPayloadErrors())
        }
}

data class MCPOAuthAuthorizationInput(
    val clientId: String,
    val redirectUri: String,
    val responseType: String,
    val codeChallenge: String?,
    val codeChallengeMethod: String?,
    val scope: String?,
    val resource: String?,
    val state: String?,
) {
    fun toRequest() = MCPOAuthAuthorizationRequestInput(
        clientId = clientId,
        redirectUri = redirectUri,
        responseType = responseType,
        codeChallenge = codeChallenge,
        codeChallengeMethod = codeChallengeMethod,
        scope = scope,
        resource = resource,
        state = state,
    )
}

data class RevokeMCPOAuthGrantInput(
    val id: String,
)

data class RevokeMCPOAuthGrantsInput(
    val accountId: Int?,
)

class MCPOAuthAuthorizationPayload(
    errors: List<PayloadUserError>? = null,
    val redirectUri: String? = null,
    val error: MCPOAuthAuthorizationError? = null,
) : PayloadInterface(errors)

class RevokeMCPOAuthGrantsPayload(
    errors: List<PayloadUserError>? = null,
    val count: Int? = null,
) : PayloadInterface(errors)
