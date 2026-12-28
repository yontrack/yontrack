package net.nemerosa.ontrack.extension.mcp.oauth

import net.nemerosa.ontrack.model.security.Account
import org.springframework.http.HttpStatus
import java.net.URI
import java.time.LocalDateTime

/**
 * How an OAuth client of the MCP server identified itself
 */
enum class MCPOAuthClientKind {
    /** Client ID Metadata Document: the client ID is the URL of its metadata */
    CIMD,

    /** Dynamic Client Registration (RFC 7591) */
    DCR,
}

/**
 * OAuth client of the MCP server: a registration, or a cached metadata document.
 *
 * @property clientId Client ID - the URL of the document for [MCPOAuthClientKind.CIMD]
 * @property kind How the client identified itself
 * @property clientName `client_name` the client gave, if any
 * @property clientUri `client_uri` the client gave, if any
 * @property logoUri `logo_uri` the client gave, if any
 * @property redirectUris Declared redirect URIs
 * @property created When the client was registered, or its document first fetched
 * @property expires For a document, when it must be fetched again
 * @property firstAuthorized When the client first exchanged a code for tokens
 */
data class MCPOAuthClient(
    val clientId: String,
    val kind: MCPOAuthClientKind,
    val clientName: String?,
    val clientUri: String?,
    val logoUri: String?,
    val redirectUris: List<String>,
    val created: LocalDateTime,
    val expires: LocalDateTime? = null,
    val firstAuthorized: LocalDateTime? = null,
) {
    /**
     * Name to show: `client_name`, else the host of the client ID (a document URL) or of the first
     * redirect URI
     */
    val name: String
        get() = clientName?.takeIf { it.isNotBlank() }
            ?: hostOf(clientId)
            ?: redirectUris.firstOrNull()?.let { MCPOAuthRedirectUris.hostOf(it) }
            ?: clientId

    private fun hostOf(uri: String): String? =
        try {
            URI(uri).host
        } catch (_: Exception) {
            null
        }
}

/**
 * Consent of an account to a client: the client acts as the account on the MCP server.
 *
 * @property id UUID
 * @property accountId Account which authorized the client
 * @property clientId Client
 * @property redirectUri Redirect URI of the last authorization
 * @property created When the client was first authorized
 * @property lastUsed Last use on the MCP server, at most 5 minutes off
 * @property expires End of the grant, pushed back by each refresh token
 * @property revoked When the grant was revoked
 */
data class MCPOAuthGrant(
    val id: String,
    val accountId: Int,
    val clientId: String,
    val redirectUri: String,
    val created: LocalDateTime,
    val lastUsed: LocalDateTime?,
    val expires: LocalDateTime,
    val revoked: LocalDateTime?,
)

/**
 * A grant, with its client and its account
 */
data class MCPOAuthGrantRecord(
    val grant: MCPOAuthGrant,
    val client: MCPOAuthClient,
    val account: Account,
)

/**
 * Authorization code, as stored: its hash only
 */
data class MCPOAuthCode(
    val hash: String,
    val grantId: String,
    val clientId: String,
    val redirectUri: String,
    val codeChallenge: String,
    val resource: String?,
    val created: LocalDateTime,
    val expires: LocalDateTime,
)

/**
 * Kind of token
 */
enum class MCPOAuthTokenKind {
    ACCESS,
    REFRESH,
}

/**
 * Token, as stored: its hash only, with what the use of it needs to know of its grant.
 */
data class MCPOAuthTokenRecord(
    val hash: String,
    val kind: MCPOAuthTokenKind,
    val resource: String,
    val expires: LocalDateTime,
    val rotated: LocalDateTime?,
    val grant: MCPOAuthGrant,
    val clientName: String,
    val clientKind: MCPOAuthClientKind,
)

/**
 * Authorization request, as `/oauth/authorize` received it, the names of its parameters in
 * camel case
 */
data class MCPOAuthAuthorizationRequestInput(
    val clientId: String,
    val redirectUri: String,
    val responseType: String,
    val codeChallenge: String? = null,
    val codeChallengeMethod: String? = null,
    val scope: String? = null,
    val resource: String? = null,
    val state: String? = null,
)

/**
 * Error of an authorization request.
 *
 * @property code OAuth error code
 * @property description Human-readable description
 * @property redirectUri Where to send the browser - the redirect URI with the error - when the error
 * may be sent to the client; null when it must not be
 */
data class MCPOAuthAuthorizationError(
    val code: String,
    val description: String,
    val redirectUri: String?,
)

/**
 * Validated authorization request
 */
data class MCPOAuthAuthorizationRequest(
    val client: MCPOAuthClient,
    val redirectUri: String,
    val redirectHost: String,
    val scope: String,
    val resource: String,
    val alreadyGranted: Boolean,
)

/**
 * Outcome of the validation of an authorization request: exactly one of [request] and [error]
 */
data class MCPOAuthAuthorizationCheck(
    val request: MCPOAuthAuthorizationRequest? = null,
    val error: MCPOAuthAuthorizationError? = null,
)

/**
 * Outcome of an approval or of a denial: where to send the browser, or an error which must not be
 * sent to the client
 */
data class MCPOAuthAuthorizationOutcome(
    val redirectUri: String? = null,
    val error: MCPOAuthAuthorizationError? = null,
)

/**
 * Answer of the token endpoint
 */
data class MCPOAuthTokenResponse(
    val accessToken: String,
    val expiresIn: Long,
    val refreshToken: String,
    val scope: String,
) {
    fun toJson(): Map<String, Any> = mapOf(
        "access_token" to accessToken,
        "token_type" to "Bearer",
        "expires_in" to expiresIn,
        "refresh_token" to refreshToken,
        "scope" to scope,
    )
}

/**
 * An OAuth error of a machine endpoint (RFC 6749 §5.2, RFC 7591 §3.2.2), answered as
 * `{"error": ..., "error_description": ...}`.
 *
 * @property error OAuth error code
 * @property description Human-readable description
 * @property status HTTP status of the answer
 */
class MCPOAuthException(
    val error: String,
    val description: String,
    val status: HttpStatus = if (error == MCPOAuthErrors.INVALID_CLIENT) HttpStatus.UNAUTHORIZED else HttpStatus.BAD_REQUEST,
) : RuntimeException("$error: $description") {
    fun toJson(): Map<String, String> = mapOf(
        "error" to error,
        "error_description" to description,
    )
}

/**
 * OAuth error codes
 */
object MCPOAuthErrors {
    const val INVALID_REQUEST = "invalid_request"
    const val INVALID_CLIENT = "invalid_client"
    const val INVALID_GRANT = "invalid_grant"
    const val UNAUTHORIZED_CLIENT = "unauthorized_client"
    const val UNSUPPORTED_GRANT_TYPE = "unsupported_grant_type"
    const val UNSUPPORTED_RESPONSE_TYPE = "unsupported_response_type"
    const val INVALID_SCOPE = "invalid_scope"
    const val INVALID_TARGET = "invalid_target"
    const val ACCESS_DENIED = "access_denied"
    const val TEMPORARILY_UNAVAILABLE = "temporarily_unavailable"
    const val INVALID_REDIRECT_URI = "invalid_redirect_uri"
    const val INVALID_CLIENT_METADATA = "invalid_client_metadata"
}

/**
 * The only scope
 */
const val MCP_OAUTH_SCOPE = "mcp"
