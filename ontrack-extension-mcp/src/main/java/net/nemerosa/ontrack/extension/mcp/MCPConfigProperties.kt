package net.nemerosa.ontrack.extension.mcp

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.common.api.APIName
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Static configuration of the MCP server (ADR 0026).
 *
 * Independent of the AI assistant (`ontrack.config.extension.ai.enabled`): the MCP server calls no
 * model, and needs no provider. The limits of the tool calls are those of the assistant,
 * `ontrack.config.extension.ai.tool-timeout` and `ontrack.config.extension.ai.tool-result-max-size`.
 */
@Component
@ConfigurationProperties(prefix = MCPConfigProperties.PREFIX)
@APIName("MCP server configuration")
@APIDescription(
    "Configuration of the MCP server, through which the MCP clients - the agents - read Yontrack " +
            "as their users."
)
class MCPConfigProperties {

    @APIDescription(
        "Enables the MCP server, on `POST /mcp`, with its OAuth discovery metadata on " +
                "`/.well-known/oauth-protected-resource`. Disabled by default: neither exists. It " +
                "needs no model provider, and is covered by the `extension.ai` licensed feature."
    )
    var enabled: Boolean = false

    @APIDescription(
        "Origins, besides the UI URL (`ontrack.config.url`), from which a browser may call the MCP " +
                "server - for a browser-based MCP client, as `https://host[:port]`. A request with " +
                "any other `Origin` header is forbidden (`403`), against DNS rebinding; a request " +
                "without one - a non-browser client - is not concerned. Empty by default."
    )
    var allowedOrigins: List<String> = emptyList()

    @APIDescription(
        "Yontrack as the OAuth 2.1 authorization server of the MCP clients (ADR 0028): the clients " +
                "identify themselves by a metadata document (CIMD) or a registration (DCR), the users " +
                "sign in and approve them in the UI, and Yontrack issues the tokens `/mcp` accepts."
    )
    var oauth = OAuthProperties()

    /**
     * Authorization server of the MCP clients (#2314, ADR 0028)
     */
    class OAuthProperties {

        @APIDescription(
            "Validity of an access token. Only `/mcp` accepts it. As a duration, `1h` by default."
        )
        var accessTokenValidity: Duration = Duration.ofHours(1)

        @APIDescription(
            "Validity of a refresh token. Each refresh gives a new one, valid that long again: the " +
                    "authorization lives as long as the client keeps refreshing. As a duration, `30d` " +
                    "by default."
        )
        var refreshTokenValidity: Duration = Duration.ofDays(30)

        @APIDescription(
            "Validity of an authorization code, single use. As a duration, `60s` by default."
        )
        var codeValidity: Duration = Duration.ofSeconds(60)

        @APIDescription(
            "Hosts the redirect URIs of the clients may point at, as `claude.ai` or `localhost` - " +
                    "the exact host, case ignored. Applies to the metadata documents and to the " +
                    "registrations alike. Empty by default: any host."
        )
        var allowedRedirectHosts: List<String> = emptyList()

        @APIDescription("Client ID Metadata Documents (CIMD): the client ID is the URL of its metadata")
        var cimd = CIMDProperties()

        @APIDescription("Dynamic Client Registration (DCR, RFC 7591), on `POST /oauth/register`")
        var dcr = DCRProperties()
    }

    class CIMDProperties {

        @APIDescription(
            "Accepts the clients identified by the URL of their metadata document, fetched by " +
                    "Yontrack. Enabled by default."
        )
        var enabled: Boolean = true

        @APIDescription(
            "Longest time a fetched metadata document is kept in the database, whatever its HTTP " +
                    "cache headers say. As a duration, `24h` by default."
        )
        var maxCache: Duration = Duration.ofHours(24)

        @APIDescription(
            "Accepts a metadata document served over plain `http` - for tests only, never in " +
                    "production. Disabled by default: the URL must be `https`."
        )
        var allowHttp: Boolean = false

        @APIDescription(
            "Accepts a metadata document whose host resolves to a loopback, link-local (cloud " +
                    "metadata included), private, unspecified or multicast address - for tests " +
                    "only, never in production. Disabled by default: such a document is refused, " +
                    "so that a client ID cannot make Yontrack call its own network."
        )
        var allowPrivateAddresses: Boolean = false

        @APIDescription(
            "Time allowed to fetch a metadata document, from the connection to the end of its " +
                    "content. As a duration, `5s` by default."
        )
        var timeout: Duration = Duration.ofSeconds(5)
    }

    class DCRProperties {

        @APIDescription(
            "Opens `POST /oauth/register` to the registration of public clients. Enabled by " +
                    "default; when disabled, the endpoint is not found and the registered clients " +
                    "are refused."
        )
        var enabled: Boolean = true

        @APIDescription(
            "Time after which a registration that never completed an authorization is deleted. " +
                    "As a duration, `24h` by default."
        )
        var unusedRetention: Duration = Duration.ofHours(24)
    }

    companion object {
        /**
         * Prefix of the properties
         */
        const val PREFIX = "ontrack.config.extension.mcp"

        /**
         * Enabling the server
         */
        const val ENABLED = "$PREFIX.enabled"
    }
}
