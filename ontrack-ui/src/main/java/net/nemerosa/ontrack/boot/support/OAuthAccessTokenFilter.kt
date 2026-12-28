package net.nemerosa.ontrack.boot.support

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import net.nemerosa.ontrack.model.security.OAuthAccessTokenAuthenticator
import net.nemerosa.ontrack.model.security.OAuthProtectedResource
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.HttpHeaders
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Authenticates a request on the path of an [OAuth protected resource][OAuthProtectedResource] - the
 * MCP server - carrying an access token issued by Yontrack (`Authorization: Bearer`), through the
 * [OAuthAccessTokenAuthenticator] of the extension serving it (#2314, ADR 0028).
 *
 * On such a path, the bearer token is never decoded as a JWT of the identity provider
 * ([OAuthProtectedResources.bearerTokenResolver]): a token which the authenticator does not accept -
 * an IdP JWT included - is refused with a `401` and `error="invalid_token"`, pointing at the
 * metadata of the resource. Without any authenticator, every bearer token is refused there. An
 * `X-Ontrack-Token` is read afterwards by [TokenSecurityFilter], unchanged.
 *
 * The authentication is kept in the request attributes, as the one of [TokenSecurityFilter].
 */
@Component
class OAuthAccessTokenFilter(
    private val oauthProtectedResources: OAuthProtectedResources,
    private val authenticators: ObjectProvider<OAuthAccessTokenAuthenticator>,
) : OncePerRequestFilter() {

    private val securityContextRepository = RequestAttributeSecurityContextRepository()

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        val resource = oauthProtectedResources.protectedResourceOf(request)
        val token = resource?.let { bearerToken(request) }
        if (resource != null && token != null) {
            val authenticator = authenticators.ifAvailable
            val success = authenticator != null && token.isNotBlank() &&
                    authenticator.authenticate(token, resource.path)
            if (!success) {
                SecurityContextHolder.clearContext()
                oauthProtectedResources.entryPoint.commence(
                    request,
                    response,
                    InvalidBearerTokenException(INVALID_TOKEN),
                )
                return
            }
            securityContextRepository.saveContext(SecurityContextHolder.getContext(), request, response)
        }
        filterChain.doFilter(request, response)
    }

    /**
     * Bearer token of the `Authorization` header, if any
     */
    private fun bearerToken(request: HttpServletRequest): String? {
        val header = request.getHeader(HttpHeaders.AUTHORIZATION) ?: return null
        return if (header.startsWith(BEARER, ignoreCase = true)) {
            header.substring(BEARER.length).trim()
        } else {
            null
        }
    }

    companion object {
        private const val BEARER = "Bearer "
        private const val INVALID_TOKEN = "The access token is not valid for this resource"
    }
}
