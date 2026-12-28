package net.nemerosa.ontrack.extension.mcp.oauth

import tools.jackson.databind.JsonNode

/**
 * Yontrack as the OAuth 2.1 authorization server of its MCP clients (#2314, ADR 0028).
 *
 * The machine endpoints (metadata, registration, token, revocation) call it unauthenticated; the
 * authorization request is validated, approved or denied by the current user, through the consent
 * page of the UI; the grants are listed and revoked by their account or an administrator.
 */
interface MCPOAuthService {

    /**
     * Whether the authorization server is served: the MCP server enabled and the licence with the
     * `extension.ai` feature
     */
    val available: Boolean

    /**
     * Whether the clients of this kind are accepted now (`cimd.enabled`, `dcr.enabled`): the
     * clients of a disabled kind are cut off, their tokens refused
     */
    fun isClientKindEnabled(kind: MCPOAuthClientKind): Boolean

    /**
     * Registers a public client (DCR, RFC 7591)
     *
     * @param metadata Metadata of the client, as a JSON object
     * @return The registered client
     * @throws MCPOAuthException `invalid_redirect_uri` or `invalid_client_metadata`
     */
    fun register(metadata: JsonNode): MCPOAuthClient

    /**
     * Validates an authorization request for the current user, who must be a person holding
     * `McpUse`
     */
    fun checkAuthorization(input: MCPOAuthAuthorizationRequestInput): MCPOAuthAuthorizationCheck

    /**
     * Approves an authorization request for the current user: creates or reuses the grant, and an
     * authorization code
     */
    fun approveAuthorization(input: MCPOAuthAuthorizationRequestInput): MCPOAuthAuthorizationOutcome

    /**
     * Denies an authorization request
     */
    fun denyAuthorization(input: MCPOAuthAuthorizationRequestInput): MCPOAuthAuthorizationOutcome

    /**
     * Token endpoint: `authorization_code` or `refresh_token`.
     *
     * @param parameters Form parameters of the request, each one given once
     * @param baseUrl Base URL of the request - the resource defaults to `<baseUrl>/mcp`
     * @throws MCPOAuthException The OAuth error to answer
     */
    fun token(parameters: Map<String, String>, baseUrl: String): MCPOAuthTokenResponse

    /**
     * Revokes a token (RFC 7009) - the whole grant for a refresh token. Unknown tokens, or tokens of
     * another client, are ignored.
     */
    fun revoke(token: String, clientId: String?)

    /**
     * Live grants of the current user, or of the account [accountId] for an administrator
     */
    fun getGrants(accountId: Int?): List<MCPOAuthGrantRecord>

    /**
     * Revokes a grant - one of the current user's, or any for an administrator
     *
     * @return Number of grants revoked, 0 or 1
     */
    fun revokeGrant(id: String): Int

    /**
     * Revokes all the grants of the current user, or of the account [accountId] for an administrator
     *
     * @return Number of grants revoked
     */
    fun revokeGrants(accountId: Int?): Int

    /**
     * Deletes the expired codes and tokens, the dead grants, the unused registrations and the
     * expired documents nobody uses
     *
     * @return Number of rows deleted
     */
    fun purge(): Int
}
