package net.nemerosa.ontrack.extension.mcp.oauth

import java.net.URI
import java.net.URISyntaxException
import java.net.URLEncoder

/**
 * The redirect URIs of the clients of the authorization server (#2314): which ones a client may
 * declare, which host allow-list they pass, how a requested one matches a declared one, and how the
 * answer is appended to one.
 *
 * A redirect URI is absolute, without fragment, at most [MAX_LENGTH] characters, and either:
 *
 * - `https`, with a host;
 * - `http` on a loopback host only - `localhost`, `127.0.0.1`, `[::1]` - for the native clients
 *   (RFC 8252 §7.3), whose port may then differ between the declared and the requested URI;
 * - a private-use scheme of a native client (RFC 8252 §7.1), as `cursor://...`, except the schemes
 *   a browser would run or read locally (`javascript`, `data`, `file`, ...).
 */
object MCPOAuthRedirectUris {

    /** Longest redirect URI accepted */
    const val MAX_LENGTH = 2000

    private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "[::1]", "::1")

    private val FORBIDDEN_SCHEMES = setOf(
        "javascript", "data", "file", "vbscript", "about", "blob", "filesystem", "ws", "wss", "ftp",
    )

    /**
     * Why a redirect URI cannot be declared, null when it can
     *
     * @param uri Redirect URI
     * @param allowedHosts Allow-list of hosts, empty for any
     */
    fun problem(uri: String, allowedHosts: List<String>): String? {
        if (uri.isBlank()) return "The redirect URI is empty."
        if (uri.length > MAX_LENGTH) return "The redirect URI is longer than $MAX_LENGTH characters."
        val parsed = parse(uri) ?: return "The redirect URI is not a valid URI: $uri"
        if (!parsed.isAbsolute) return "The redirect URI must be absolute: $uri"
        if (parsed.rawFragment != null) return "The redirect URI must have no fragment: $uri"
        val scheme = parsed.scheme.lowercase()
        when {
            scheme == "https" -> if (parsed.host.isNullOrBlank()) return "The redirect URI has no host: $uri"
            scheme == "http" -> if (!isLoopback(parsed)) {
                return "A redirect URI in http must be on a loopback host (localhost, 127.0.0.1, [::1]): $uri"
            }

            scheme in FORBIDDEN_SCHEMES -> return "The scheme $scheme is not allowed for a redirect URI: $uri"
        }
        if (!isHostAllowed(parsed, allowedHosts)) {
            return "The host of the redirect URI is not allowed: $uri"
        }
        return null
    }

    /**
     * Whether the host of a redirect URI is in the allow-list - always, when the list is empty
     */
    fun isHostAllowed(uri: String, allowedHosts: List<String>): Boolean =
        parse(uri)?.let { isHostAllowed(it, allowedHosts) } ?: false

    private fun isHostAllowed(uri: URI, allowedHosts: List<String>): Boolean {
        val hosts = allowedHosts.map { it.trim().lowercase() }.filter { it.isNotBlank() }
        if (hosts.isEmpty()) return true
        val host = uri.host?.lowercase() ?: return false
        return host in hosts || host.removePrefix("[").removeSuffix("]") in hosts
    }

    /**
     * Whether a requested redirect URI matches one of the declared ones: the very same string, or,
     * for a loopback `http` URI, the same but for the port (RFC 8252 §7.3)
     */
    fun matches(declared: List<String>, requested: String): Boolean =
        declared.any { matches(it, requested) }

    private fun matches(declared: String, requested: String): Boolean {
        if (declared == requested) return true
        val d = parse(declared) ?: return false
        val r = parse(requested) ?: return false
        return d.scheme.equals("http", ignoreCase = true) &&
                r.scheme.equals("http", ignoreCase = true) &&
                isLoopback(d) && isLoopback(r) &&
                d.host.equals(r.host, ignoreCase = true) &&
                d.rawPath == r.rawPath &&
                d.rawQuery == r.rawQuery &&
                r.rawFragment == null
    }

    /**
     * Host of a redirect URI, as the consent page shows it - for a private-use scheme without host,
     * the scheme
     */
    fun hostOf(uri: String): String {
        val parsed = parse(uri) ?: return uri
        return parsed.host ?: parsed.scheme ?: uri
    }

    /**
     * The redirect URI with parameters appended to its query - the null ones left out
     */
    fun withParameters(uri: String, parameters: Map<String, String?>): String {
        val query = parameters.entries
            .filter { it.value != null }
            .joinToString("&") { (name, value) ->
                "${encode(name)}=${encode(value!!)}"
            }
        if (query.isEmpty()) return uri
        val separator = if (uri.contains('?')) {
            if (uri.endsWith("?") || uri.endsWith("&")) "" else "&"
        } else {
            "?"
        }
        return uri + separator + query
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    private fun isLoopback(uri: URI): Boolean =
        uri.host?.lowercase()?.let { it in LOOPBACK_HOSTS } ?: false

    private fun parse(uri: String): URI? =
        try {
            URI(uri)
        } catch (_: URISyntaxException) {
            null
        }
}
