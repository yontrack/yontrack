package net.nemerosa.ontrack.boot.support

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import net.nemerosa.ontrack.model.security.OAuthProtectedResource
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.HttpStatus
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.oauth2.server.resource.BearerTokenError
import org.springframework.security.oauth2.server.resource.OAuth2ProtectedResourceMetadata
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.util.UrlUtils
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.util.UriComponentsBuilder

/**
 * The OAuth metadata (RFC 9728) of the [resources][OAuthProtectedResource] of the API - the MCP
 * server (#2303) - whose authorization server is Yontrack itself (#2314, ADR 0028).
 *
 * Spring Security serves the metadata itself, on `/.well-known/oauth-protected-resource` and below,
 * for any resource server. Here:
 *
 * - [guard]: the metadata of an [available][OAuthProtectedResource.available] resource only, at
 *   `/.well-known/oauth-protected-resource{path}` or, for the first one, at the bare
 *   `/.well-known/oauth-protected-resource`; any other is not found (`404`) - where there is no
 *   such resource, none is;
 * - [customize]: the metadata gives the resource itself, from the URL of the request, and the base
 *   URL of the request - Yontrack - as its authorization server, never the identity provider;
 * - [bearerTokenResolver]: on the path of a resource, available or not, the bearer token is not
 *   given to the JWT decoder of the identity provider - [OAuthAccessTokenFilter] reads it;
 * - [entryPoint]: a `401` on an available resource points at its metadata, in the
 *   `resource_metadata` parameter of its `WWW-Authenticate: Bearer` header - and only there.
 */
@Component
class OAuthProtectedResources(
    private val resources: ObjectProvider<OAuthProtectedResource>,
) {

    private val available: List<OAuthProtectedResource>
        get() = resources.orderedStream().filter { it.available }.toList()

    /**
     * Available resource whose metadata a request for `/.well-known/oauth-protected-resource...`
     * asks for, null if none
     */
    private fun metadataOf(request: HttpServletRequest): OAuthProtectedResource? {
        val suffix = pathOf(request).removePrefix(METADATA_PATH)
        val resources = available
        return if (suffix.isEmpty() || suffix == "/") {
            resources.firstOrNull()
        } else {
            resources.firstOrNull { it.path == suffix }
        }
    }

    /**
     * Refuses the requests for the metadata of no available resource, before Spring Security answers
     * them.
     */
    val guard = object : OncePerRequestFilter() {
        override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
            val path = pathOf(request)
            if ((path == METADATA_PATH || path.startsWith("$METADATA_PATH/")) && metadataOf(request) == null) {
                // Not `sendError`: the error page is behind the authentication
                response.status = HttpStatus.NOT_FOUND.value()
            } else {
                filterChain.doFilter(request, response)
            }
        }
    }

    /**
     * Customizes the metadata of a resource, given through the bare path or its own.
     */
    fun customize(builder: OAuth2ProtectedResourceMetadata.Builder) {
        builder.claims { claims ->
            // `resource` is the URL of the request, without the well-known prefix: the base URL
            // alone, for the bare path
            val resource = claims[RESOURCE]?.toString()?.trimEnd('/') ?: return@claims
            val known = available.map { it.path }
            val path = known.firstOrNull { resource.endsWith(it) }
            val base = if (path != null) {
                resource.removeSuffix(path)
            } else {
                known.firstOrNull()?.let { claims[RESOURCE] = resource + it }
                resource
            }
            // Yontrack is the authorization server, at the base URL of the request
            claims[AUTHORIZATION_SERVERS] = listOf(base)
        }
    }

    /**
     * Resolves the bearer token of a request for the JWT decoder of the identity provider: never
     * on the path of a protected resource, available or not, where a bearer token is a token issued
     * by Yontrack, which [OAuthAccessTokenFilter] reads.
     */
    val bearerTokenResolver = object : BearerTokenResolver {
        private val default = DefaultBearerTokenResolver()
        override fun resolve(request: HttpServletRequest): String? =
            if (protectedResourceOf(request) != null) null else default.resolve(request)
    }

    /**
     * The protected resource, available or not, whose path the request is on - null if none
     */
    fun protectedResourceOf(request: HttpServletRequest): OAuthProtectedResource? {
        val path = pathOf(request)
        return resources.orderedStream().toList().firstOrNull { path == it.path || path.startsWith("${it.path}/") }
    }

    /**
     * Entry point of the API for an unauthenticated request, a `401`: the one of Spring Security for
     * a bearer token, the `resource_metadata` parameter given only for an available resource.
     */
    val entryPoint = AuthenticationEntryPoint { request, response, authException ->
        val parameters = linkedMapOf<String, String>()
        var status = HttpStatus.UNAUTHORIZED
        if (authException is OAuth2AuthenticationException) {
            val error = authException.error
            parameters["error"] = error.errorCode
            error.description?.takeIf { it.isNotBlank() }?.let { parameters["error_description"] = it }
            error.uri?.takeIf { it.isNotBlank() }?.let { parameters["error_uri"] = it }
            if (error is BearerTokenError) {
                error.scope?.takeIf { it.isNotBlank() }?.let { parameters["scope"] = it }
                status = error.httpStatus
            }
        }
        resourceOf(request)?.let { resource ->
            parameters["resource_metadata"] = baseUrl(request) + METADATA_PATH + resource.path
        }
        val header = if (parameters.isEmpty()) {
            "Bearer"
        } else {
            "Bearer " + parameters.entries.joinToString(", ") { (name, value) -> "$name=\"$value\"" }
        }
        response.addHeader(WWW_AUTHENTICATE, header)
        response.status = status.value()
    }

    private fun resourceOf(request: HttpServletRequest): OAuthProtectedResource? {
        val path = pathOf(request)
        return available.firstOrNull { path == it.path || path.startsWith("${it.path}/") }
    }

    companion object {
        const val METADATA_PATH = "/.well-known/oauth-protected-resource"
        private const val RESOURCE = "resource"
        private const val AUTHORIZATION_SERVERS = "authorization_servers"
        private const val WWW_AUTHENTICATE = "WWW-Authenticate"

        private fun pathOf(request: HttpServletRequest): String =
            request.requestURI.removePrefix(request.contextPath)

        private fun baseUrl(request: HttpServletRequest): String =
            UriComponentsBuilder.fromUriString(UrlUtils.buildFullRequestUrl(request))
                .replacePath(request.contextPath)
                .replaceQuery(null)
                .fragment(null)
                .build()
                .toUriString()
    }
}
