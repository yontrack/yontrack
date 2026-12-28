package net.nemerosa.ontrack.extension.mcp.oauth

import jakarta.servlet.http.HttpServletRequest
import net.nemerosa.ontrack.extension.mcp.MCPConfigProperties
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.util.UriComponentsBuilder
import java.net.URLDecoder

/**
 * The machine endpoints of the authorization server of the MCP clients (#2314, ADR 0028), called
 * without any authentication ([MCPOAuthWebSecurity]):
 *
 * - `GET /.well-known/oauth-authorization-server` - the metadata (RFC 8414);
 * - `POST /oauth/register` - the registration of public clients (RFC 7591), when enabled;
 * - `POST /oauth/token` - the `authorization_code` and `refresh_token` grants;
 * - `POST /oauth/revoke` - the revocation of a token (RFC 7009).
 *
 * The token and revocation endpoints read their parameters from the form body only, and refuse a
 * secret - a code, a verifier, a token - given in the URL, where logs and proxies would keep it.
 *
 * The authorization endpoint itself, `/oauth/authorize`, is a page of the UI. Each endpoint is not
 * found (`404`) unless the MCP server is enabled and the licence has the `extension.ai` feature -
 * answered as a status, never through the error page, which is behind the authentication.
 */
@RestController
class MCPOAuthController(
    private val mcpOAuthService: MCPOAuthService,
    private val mcpConfigProperties: MCPConfigProperties,
    private val ontrackConfigProperties: OntrackConfigProperties,
) {

    @GetMapping(METADATA_PATH, produces = [MediaType.APPLICATION_JSON_VALUE])
    fun metadata(request: UriComponentsBuilder): ResponseEntity<Map<String, Any>> {
        if (!mcpOAuthService.available) return notFound()
        val base = baseUrl(request)
        val config = mcpConfigProperties.oauth
        val metadata = buildMap {
            put("issuer", base)
            put("authorization_endpoint", ontrackConfigProperties.url.trimEnd('/') + AUTHORIZE_PATH)
            put("token_endpoint", base + TOKEN_PATH)
            if (config.dcr.enabled) {
                put("registration_endpoint", base + REGISTER_PATH)
            }
            put("revocation_endpoint", base + REVOKE_PATH)
            put("response_types_supported", listOf("code"))
            put("grant_types_supported", listOf("authorization_code", "refresh_token"))
            put("code_challenge_methods_supported", listOf(MCPOAuthTokens.S256))
            put("token_endpoint_auth_methods_supported", listOf("none"))
            put("revocation_endpoint_auth_methods_supported", listOf("none"))
            put("scopes_supported", listOf(MCP_OAUTH_SCOPE))
            if (config.cimd.enabled) {
                put("client_id_metadata_document_supported", true)
            }
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(metadata)
    }

    @PostMapping(REGISTER_PATH, produces = [MediaType.APPLICATION_JSON_VALUE])
    fun register(@RequestBody(required = false) body: String?): ResponseEntity<Map<String, Any?>> {
        if (!mcpOAuthService.available || !mcpConfigProperties.oauth.dcr.enabled) return notFound()
        return try {
            val json = try {
                body?.takeIf { it.isNotBlank() }?.parseAsJson()
            } catch (_: Exception) {
                null
            } ?: throw MCPOAuthException(MCPOAuthErrors.INVALID_CLIENT_METADATA, "The body must be a JSON object.")
            val client = mcpOAuthService.register(json)
            ResponseEntity.status(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .body(
                    buildMap {
                        put("client_id", client.clientId)
                        put("client_id_issued_at", client.created.toEpochSecond(java.time.ZoneOffset.UTC))
                        client.clientName?.let { put("client_name", it) }
                        client.clientUri?.let { put("client_uri", it) }
                        client.logoUri?.let { put("logo_uri", it) }
                        put("redirect_uris", client.redirectUris)
                        put("grant_types", listOf("authorization_code", "refresh_token"))
                        put("response_types", listOf("code"))
                        put("token_endpoint_auth_method", "none")
                    }
                )
        } catch (error: MCPOAuthException) {
            errorOf(error)
        }
    }

    @PostMapping(
        TOKEN_PATH,
        consumes = [MediaType.APPLICATION_FORM_URLENCODED_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun token(
        servletRequest: HttpServletRequest,
        request: UriComponentsBuilder,
    ): ResponseEntity<Map<String, Any?>> {
        if (!mcpOAuthService.available) return notFound()
        return try {
            val response = mcpOAuthService.token(formOf(servletRequest), baseUrl(request))
            ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(response.toJson())
        } catch (error: MCPOAuthException) {
            errorOf(error)
        }
    }

    @PostMapping(
        REVOKE_PATH,
        consumes = [MediaType.APPLICATION_FORM_URLENCODED_VALUE],
    )
    fun revoke(servletRequest: HttpServletRequest): ResponseEntity<Map<String, Any?>> {
        if (!mcpOAuthService.available) return notFound()
        return try {
            val form = formOf(servletRequest)
            val token = form["token"]?.takeIf { it.isNotBlank() }
                ?: throw MCPOAuthException(MCPOAuthErrors.INVALID_REQUEST, "token is missing.")
            mcpOAuthService.revoke(token, form["client_id"]?.takeIf { it.isNotBlank() })
            ResponseEntity.ok().cacheControl(CacheControl.noStore()).build()
        } catch (error: MCPOAuthException) {
            errorOf(error)
        }
    }

    /**
     * The parameters of the form body of a request, each given at most once (RFC 6749 §3.2). The
     * servlet request merges those of the URL in, first: they are taken out, and a secret among
     * them is refused.
     */
    private fun formOf(request: HttpServletRequest): Map<String, String> {
        val query = queryParameterCounts(request.queryString)
        SECRET_PARAMETERS.firstOrNull { it in query }?.let { name ->
            throw MCPOAuthException(
                MCPOAuthErrors.INVALID_REQUEST,
                "$name must be given in the body of the request, never in its URL.",
            )
        }
        return request.parameterMap.mapNotNull { (name, values) ->
            val body = values.drop(query[name] ?: 0)
            when {
                body.isEmpty() -> null
                body.size > 1 -> throw MCPOAuthException(MCPOAuthErrors.INVALID_REQUEST, "$name is given more than once.")
                else -> name to (body.first() ?: "")
            }
        }.toMap()
    }

    private fun <T : Any> notFound(): ResponseEntity<T> = ResponseEntity.status(HttpStatus.NOT_FOUND).build()

    private fun errorOf(error: MCPOAuthException): ResponseEntity<Map<String, Any?>> =
        ResponseEntity.status(error.status)
            .contentType(MediaType.APPLICATION_JSON)
            .cacheControl(CacheControl.noStore())
            .body(error.toJson())

    companion object {
        const val METADATA_PATH = "/.well-known/oauth-authorization-server"
        const val REGISTER_PATH = "/oauth/register"
        const val TOKEN_PATH = "/oauth/token"
        const val REVOKE_PATH = "/oauth/revoke"

        /** Path of the authorization endpoint, on the UI */
        const val AUTHORIZE_PATH = "/oauth/authorize"

        /** Parameters never accepted in the URL of the token and revocation endpoints */
        val SECRET_PARAMETERS = listOf("code", "code_verifier", "refresh_token", "token")

        /**
         * How many times each parameter is given in a query string
         */
        fun queryParameterCounts(queryString: String?): Map<String, Int> =
            queryString
                ?.split('&')
                ?.filter { it.isNotEmpty() }
                ?.map { pair ->
                    val name = pair.substringBefore('=')
                    try {
                        URLDecoder.decode(name, Charsets.UTF_8)
                    } catch (_: IllegalArgumentException) {
                        throw MCPOAuthException(MCPOAuthErrors.INVALID_REQUEST, "The query string is not valid.")
                    }
                }
                ?.groupingBy { it }
                ?.eachCount()
                ?: emptyMap()

        /** The paths of the machine endpoints */
        val PATHS = listOf(METADATA_PATH, REGISTER_PATH, TOKEN_PATH, REVOKE_PATH)

        /**
         * Base URL of a request, with its context path - from the builder Spring MVC gives for the
         * current request
         */
        fun baseUrl(request: UriComponentsBuilder): String =
            request.cloneBuilder()
                .replaceQuery(null)
                .fragment(null)
                .build()
                .toUriString()
                .trimEnd('/')
    }
}
