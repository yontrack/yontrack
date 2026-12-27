package net.nemerosa.ontrack.extension.mcp

import java.net.URI
import java.net.URISyntaxException

/**
 * The origins allowed to call the MCP server (#2306), against DNS rebinding, as the MCP
 * specification requires of a Streamable HTTP server:
 *
 * - a request without `Origin` - a non-browser client - is accepted;
 * - a request with an `Origin` is accepted only when it is one of the [allowed origins][origins],
 *   compared on scheme, host and port, [normalised][normalise].
 *
 * @param origins The allowed origins, as URLs: anything but their scheme, host and port is ignored,
 * and an entry which is no URL is dropped
 */
class MCPOrigins(origins: Collection<String>) {

    private val allowed: Set<String> = origins.mapNotNull { normalise(it) }.toSet()

    /**
     * Whether a request with this `Origin` header (null when absent) may call the server
     */
    fun isAllowed(origin: String?): Boolean =
        origin == null || normalise(origin)?.let { it in allowed } ?: false

    companion object {

        /**
         * `scheme://host[:port]` of a URL, the scheme and host in lower case, the port only when
         * not the default one of the scheme; null when the value has no scheme or no host - the
         * opaque origin `null` among them.
         */
        fun normalise(value: String): String? {
            val text = value.trim()
            if (text.isEmpty()) return null
            val uri = try {
                URI(text)
            } catch (_: URISyntaxException) {
                return null
            }
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            val port = uri.port.takeIf { it != -1 && it != defaultPort(scheme) }
            return if (port != null) "$scheme://$host:$port" else "$scheme://$host"
        }

        private fun defaultPort(scheme: String): Int = when (scheme) {
            "http" -> 80
            "https" -> 443
            else -> -1
        }
    }
}
