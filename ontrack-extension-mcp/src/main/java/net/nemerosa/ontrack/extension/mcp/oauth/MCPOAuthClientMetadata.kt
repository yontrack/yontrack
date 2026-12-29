package net.nemerosa.ontrack.extension.mcp.oauth

import tools.jackson.databind.JsonNode
import java.net.URI
import java.time.Duration

/**
 * Metadata of a public client (RFC 7591 §2), as a registration (DCR) or a metadata document (CIMD)
 * gives it, once validated.
 *
 * @property clientName `client_name`, if any
 * @property clientUri `client_uri`, if any
 * @property logoUri `logo_uri`, if any
 * @property redirectUris `redirect_uris`, at least one
 */
data class MCPOAuthClientMetadata(
    val clientName: String?,
    val clientUri: String?,
    val logoUri: String?,
    val redirectUris: List<String>,
) {

    companion object {

        private const val MAX_NAME = 200
        private const val MAX_URI = 2000
        private const val MAX_REDIRECT_URIS = 20

        /**
         * Validates the metadata of a public client.
         *
         * @param json Metadata, as a JSON object
         * @param allowedHosts Allow-list of the hosts of the redirect URIs, empty for any
         * @throws MCPOAuthException `invalid_redirect_uri` or `invalid_client_metadata`
         */
        fun parse(json: JsonNode, allowedHosts: List<String>): MCPOAuthClientMetadata {
            if (!json.isObject) {
                throw invalidMetadata("The client metadata must be a JSON object.")
            }
            // Public clients only
            val authMethod = optionalString(json, "token_endpoint_auth_method")
            if (authMethod != null && authMethod != "none") {
                throw invalidMetadata("Only public clients are supported: token_endpoint_auth_method must be none.")
            }
            if (json.has("client_secret")) {
                throw invalidMetadata("Only public clients are supported: no client_secret.")
            }
            // The code flow must be among the grant & response types the client declares; the other
            // ones are ignored (#2315) - claude.ai declares the JWT bearer grant, for example. The
            // token endpoint grants authorization_code & refresh_token only, whatever the client says.
            stringList(json, "grant_types")?.let { types ->
                if ("authorization_code" !in types) {
                    throw invalidMetadata("The authorization_code grant type is required.")
                }
            }
            stringList(json, "response_types")?.let { types ->
                if ("code" !in types) {
                    throw invalidMetadata("The code response type is required.")
                }
            }
            // Redirect URIs
            val redirectUris = stringList(json, "redirect_uris")
                ?: throw MCPOAuthException(MCPOAuthErrors.INVALID_REDIRECT_URI, "redirect_uris is required.")
            if (redirectUris.isEmpty()) {
                throw MCPOAuthException(MCPOAuthErrors.INVALID_REDIRECT_URI, "At least one redirect URI is required.")
            }
            if (redirectUris.size > MAX_REDIRECT_URIS) {
                throw MCPOAuthException(MCPOAuthErrors.INVALID_REDIRECT_URI, "At most $MAX_REDIRECT_URIS redirect URIs.")
            }
            redirectUris.forEach { uri ->
                MCPOAuthRedirectUris.problem(uri, allowedHosts)?.let {
                    throw MCPOAuthException(MCPOAuthErrors.INVALID_REDIRECT_URI, it)
                }
            }
            // Descriptive metadata
            val clientName = optionalString(json, "client_name")?.trim()?.take(MAX_NAME)?.takeIf { it.isNotBlank() }
            val clientUri = optionalHttpsUri(json, "client_uri")
            val logoUri = optionalHttpsUri(json, "logo_uri")
            return MCPOAuthClientMetadata(
                clientName = clientName,
                clientUri = clientUri,
                logoUri = logoUri,
                redirectUris = redirectUris.distinct(),
            )
        }

        /**
         * Validates a metadata document (CIMD) fetched at [url]: its `client_id` must be [url] itself.
         *
         * @throws MCPOAuthException `invalid_client` when the document is not the one of [url], or
         * any error of [parse]
         */
        fun parseDocument(url: String, json: JsonNode, allowedHosts: List<String>): MCPOAuthClientMetadata {
            if (!json.isObject) {
                throw MCPOAuthException(MCPOAuthErrors.INVALID_CLIENT, "The client metadata document is not a JSON object.")
            }
            val clientId = optionalString(json, "client_id")
            if (clientId != url) {
                throw MCPOAuthException(
                    MCPOAuthErrors.INVALID_CLIENT,
                    "The client_id of the metadata document must be its URL: $url",
                )
            }
            return parse(json, allowedHosts)
        }

        /**
         * Whether a client ID is the URL of a metadata document (CIMD): `https` - or `http`, when
         * allowed for the tests - with a host and a path, without fragment, user information nor dot
         * segments.
         */
        fun isDocumentUrl(clientId: String, allowHttp: Boolean): Boolean {
            if (clientId.length > MAX_URI) return false
            val uri = try {
                URI(clientId)
            } catch (_: Exception) {
                return false
            }
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "https" && !(allowHttp && scheme == "http")) return false
            if (uri.host.isNullOrBlank()) return false
            if (uri.rawFragment != null || uri.rawUserInfo != null) return false
            val path = uri.rawPath ?: return false
            if (path.isEmpty() || path == "/") return false
            if (path.split('/').any { it == "." || it == ".." }) return false
            return true
        }

        /**
         * How long a fetched document may be kept, from its `Cache-Control` header: its `max-age`,
         * nothing for `no-store` or `no-cache`, and never more than [max] - [max] when the header
         * says nothing.
         */
        fun cacheDuration(cacheControl: String?, max: Duration): Duration {
            if (cacheControl.isNullOrBlank()) return max
            val directives = cacheControl.split(',').map { it.trim().lowercase() }
            if (directives.any { it == "no-store" || it == "no-cache" }) return Duration.ZERO
            val maxAge = directives.firstOrNull { it.startsWith("max-age=") }
                ?.removePrefix("max-age=")
                ?.trim('"')
                ?.toLongOrNull()
                ?: return max
            return Duration.ofSeconds(maxAge.coerceAtLeast(0)).coerceAtMost(max)
        }

        private fun invalidMetadata(message: String) =
            MCPOAuthException(MCPOAuthErrors.INVALID_CLIENT_METADATA, message)

        private fun optionalString(json: JsonNode, name: String): String? {
            val node = json.get(name) ?: return null
            if (node.isNull) return null
            if (!node.isString) throw invalidMetadata("$name must be a string.")
            return node.asString()
        }

        private fun stringList(json: JsonNode, name: String): List<String>? {
            val node = json.get(name) ?: return null
            if (node.isNull) return null
            if (!node.isArray) throw invalidMetadata("$name must be an array of strings.")
            return node.values().map {
                if (!it.isString) throw invalidMetadata("$name must be an array of strings.")
                it.asString()
            }
        }

        private fun optionalHttpsUri(json: JsonNode, name: String): String? {
            val value = optionalString(json, name)?.trim()?.takeIf { it.isNotBlank() } ?: return null
            if (value.length > MAX_URI) throw invalidMetadata("$name is too long.")
            val uri = try {
                URI(value)
            } catch (_: Exception) {
                throw invalidMetadata("$name is not a valid URI.")
            }
            if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()) {
                throw invalidMetadata("$name must be an https URL.")
            }
            return value
        }
    }
}
