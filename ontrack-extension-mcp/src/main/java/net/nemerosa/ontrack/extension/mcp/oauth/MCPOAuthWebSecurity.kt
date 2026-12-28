package net.nemerosa.ontrack.extension.mcp.oauth

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain

/**
 * The machine endpoints of the authorization server of the MCP clients ([MCPOAuthController]) are
 * called without any authentication - by the MCP clients, machine to machine - with no CSRF
 * protection and no session. Their own chain matches their paths only, before the API chain, which
 * matches any request.
 *
 * Always there in a web application: the endpoints themselves answer `404` unless the MCP server is enabled and licensed.
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class MCPOAuthWebSecurity {

    @Bean
    @Order(ORDER)
    fun mcpOAuthWebSecurity(http: HttpSecurity): SecurityFilterChain {
        http.securityMatcher(*MCPOAuthController.PATHS.toTypedArray())
            .authorizeHttpRequests { it.anyRequest().permitAll() }
            .csrf { it.disable() }
            // Answers the CORS preflights, using the mappings of the web configuration
            .cors { }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
        return http.build()
    }

    companion object {
        /**
         * Before the API chain, which has no order and matches any request
         */
        const val ORDER = 20
    }
}
