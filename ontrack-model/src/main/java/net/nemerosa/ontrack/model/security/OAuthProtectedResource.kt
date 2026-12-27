package net.nemerosa.ontrack.model.security

/**
 * A resource of the API protected by its OIDC resource server, whose OAuth metadata (RFC 9728) the
 * API publishes, so that a client can discover where to get a token for it: the MCP server (#2303).
 *
 * The security of the API (`WebSecurityConfig`) serves its metadata at
 * `/.well-known/oauth-protected-resource` and `/.well-known/oauth-protected-resource{path}`, with
 * the configured issuer as its authorization server, and points a `401` on [path] at it, through the
 * `resource_metadata` parameter of the `WWW-Authenticate` header. While the resource is not
 * [available], its metadata is not found, and a `401` does not point at it.
 *
 * Contributed by an extension, as a bean, only where the resource is enabled.
 */
interface OAuthProtectedResource {

    /**
     * Path of the resource on the backend, as `/mcp`
     */
    val path: String

    /**
     * Whether the resource is served now - read on every request, for a licence which lapses to
     * hide it at once
     */
    val available: Boolean
}
