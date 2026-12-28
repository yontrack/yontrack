package net.nemerosa.ontrack.boot.support

import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest
import org.springframework.boot.actuate.endpoint.web.WebServerNamespace
import org.springframework.boot.web.server.context.WebServerApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtTypeValidator
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.context.SecurityContextHolderFilter
import org.springframework.security.web.util.matcher.OrRequestMatcher
import org.springframework.security.web.util.matcher.RequestMatcher
import org.springframework.web.context.support.WebApplicationContextUtils

@Configuration
class WebSecurityConfig(
    private val webSecurityFilter: WebSecurityFilter,
    private val tokenSecurityFilter: TokenSecurityFilter,
    private val oauthAccessTokenFilter: OAuthAccessTokenFilter,
    private val readOnlyTokenSecurityFilter: ReadOnlyTokenSecurityFilter,
    private val ontrackConfigProperties: OntrackConfigProperties,
    private val oauthProtectedResources: OAuthProtectedResources,
) {

    private val logger: Logger = LoggerFactory.getLogger(WebSecurityConfig::class.java)

    /**
     * Any request served by the separate management server - the child context Spring Boot starts
     * when `management.server.port` differs from `server.port`.
     */
    private val managementServerRequest = RequestMatcher { request ->
        WebServerApplicationContext.hasServerNamespace(
            WebApplicationContextUtils.getWebApplicationContext(request.servletContext),
            WebServerNamespace.MANAGEMENT.value,
        )
    }

    /**
     * Management end points are accessible on a separate port without any authentication needed.
     *
     * The chain covers the whole management server, not only its exposed end points: otherwise a
     * request for an end point which is not exposed falls through to the API chain and answers
     * `401`, telling the caller the end point exists behind authentication, instead of `404` (#1772).
     */
    @Bean
    fun actuatorWebSecurity(http: HttpSecurity): SecurityFilterChain {
        http.securityMatcher(OrRequestMatcher(EndpointRequest.toAnyEndpoint(), managementServerRequest))
            .authorizeHttpRequests { requests ->
                requests.anyRequest().permitAll()
            }
            .csrf { it.disable() }
        return http.build()
    }

    /**
     * The mock deployment API answers without any authentication, and only where it is enabled
     * (`ontrack.config.extension.notifications.http.mock.enabled`, see `MockDeploymentController` in
     * `ontrack-extension-notifications`): its callers are the `http` channel of this very instance,
     * under an HTTP configuration whose authentication is `none` - the demo's - and the tests.
     *
     * It reads nothing and writes nothing (a deployment is all in its id), so letting anonymous calls
     * in costs nothing; but only its own paths: the chain matches nothing else. Where the mock is
     * disabled, the chain does not exist, and its paths are refused like any unknown path of the API.
     *
     * Before the API chain, which matches any request.
     */
    @Bean
    @Order(MOCK_DEPLOYMENT_ORDER)
    @ConditionalOnProperty(name = [HTTP_MOCK_ENABLED], havingValue = "true", matchIfMissing = false)
    fun mockDeploymentWebSecurity(http: HttpSecurity): SecurityFilterChain {
        http {
            securityMatcher("$HTTP_MOCK_PATH/**")
            authorizeHttpRequests {
                authorize(anyRequest, permitAll)
            }
            csrf { disable() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
        }
        return http.build()
    }

    /**
     * API login
     *
     * The OAuth metadata of the protected resources - the MCP server, `/mcp` (#2303) - is served by
     * the resource server, before any authentication, and only for the available ones: see
     * [OAuthProtectedResources]. Their authorization server is Yontrack itself (#2314, ADR 0028): on
     * their paths, a bearer token is never decoded as a JWT of the identity provider, but read by
     * [OAuthAccessTokenFilter] as an access token issued by Yontrack; an `X-Ontrack-Token` is
     * accepted there as anywhere else.
     */
    @Bean
    fun apiWebSecurity(http: HttpSecurity): SecurityFilterChain {
        http.oauth2ResourceServer { resourceServer ->
            resourceServer.protectedResourceMetadata { metadata ->
                metadata.protectedResourceMetadataCustomizer(oauthProtectedResources::customize)
            }
        }
        http {
            authorizeHttpRequests {
                authorize("/hook/secured/**", permitAll)
                authorize(anyRequest, authenticated)
            }
            csrf { disable() }
            // Answers the CORS preflights before authentication, using the mappings of WebConfig (#1771)
            cors { }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            oauth2ResourceServer {
                jwt { }
                bearerTokenResolver = oauthProtectedResources.bearerTokenResolver
                authenticationEntryPoint = oauthProtectedResources.entryPoint
            }
            // Before the metadata filter of the resource server
            addFilterBefore<SecurityContextHolderFilter>(oauthProtectedResources.guard)
            addFilterAfter<BearerTokenAuthenticationFilter>(oauthAccessTokenFilter)
            addFilterAfter<OAuthAccessTokenFilter>(tokenSecurityFilter)
            addFilterAfter<TokenSecurityFilter>(readOnlyTokenSecurityFilter)
            addFilterAfter<ReadOnlyTokenSecurityFilter>(webSecurityFilter)
        }
        return http.build()
    }

    /**
     * Custom JWT `typ`, accepted in place of the standard `JWT`.
     *
     * Spring Boot adds every `OAuth2TokenValidator<Jwt>` bean to the validators of the JWT decoder
     * it configures, and Spring Security then leaves out its default `JwtTypeValidator.jwt()`.
     */
    @Bean
    @ConditionalOnExpression("'\${ontrack.config.security.authorization.jwt.typ:}'.trim() != ''")
    fun jwtTypeValidator(): OAuth2TokenValidator<Jwt> {
        val typ = ontrackConfigProperties.security.authorization.jwt.typ.trim()
        logger.info("Using a custom JWT `typ`: $typ")
        return JwtTypeValidator(typ)
    }

    companion object {
        /**
         * Same as `NotificationsConfigProperties.HTTP_MOCK_ENABLED`, which this module does not
         * compile against.
         */
        const val HTTP_MOCK_ENABLED = "ontrack.config.extension.notifications.http.mock.enabled"

        /**
         * Same as `MockDeploymentController.PATH`.
         */
        const val HTTP_MOCK_PATH = "/extension/notifications/http/mock"

        /**
         * Before the API chain, which has no order and matches any request.
         */
        const val MOCK_DEPLOYMENT_ORDER = 10
    }

}
