package net.nemerosa.ontrack.model.security

/**
 * Authenticates a request to an [OAuth protected resource][OAuthProtectedResource] - the MCP
 * server - from an access token issued by Yontrack itself, as the authorization server of the MCP
 * clients (#2314, ADR 0028).
 *
 * The security of the API calls it for the bearer token of a request on the path of a protected
 * resource, where the JWT of an identity provider is never decoded. Implemented by the extension
 * serving the resource; without any implementation, a bearer token on such a path is refused.
 */
interface OAuthAccessTokenAuthenticator {

    /**
     * Authenticates the security context from an access token issued by Yontrack for the resource at
     * [resourcePath].
     *
     * @param token Access token, as given in the `Authorization: Bearer` header
     * @param resourcePath Path of the resource on the backend, as `/mcp`
     * @return False when the token is unknown, expired, revoked, or bound to another resource - the
     * security context is then unchanged
     */
    fun authenticate(token: String, resourcePath: String): Boolean
}
