package net.nemerosa.ontrack.extension.mcp

import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.server.McpServer
import io.modelcontextprotocol.server.McpStatelessSyncServer
import io.modelcontextprotocol.server.transport.ServerHttpHeaderValidator
import io.modelcontextprotocol.spec.McpSchema
import net.nemerosa.ontrack.extension.ai.license.AILicense
import net.nemerosa.ontrack.extension.mcp.modern.MCP2026Adapter
import net.nemerosa.ontrack.extension.mcp.modern.MCPRequestStateCodec
import net.nemerosa.ontrack.extension.mcp.security.McpUse
import net.nemerosa.ontrack.model.security.OAuthProtectedResource
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.support.EnvService
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcModernServerTransport
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.servlet.function.RouterFunction
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse
import io.modelcontextprotocol.modern.McpSchema as ModernSchema
import io.modelcontextprotocol.modern.server.McpServer as ModernServer

/**
 * The MCP server (ADR 0026, ADR 0027): the official MCP Java SDK, on the WebMVC Streamable HTTP
 * transport, at `POST /mcp`, serving **both protocol eras**:
 *
 * - a request with the `Mcp-Method` header, or `MCP-Protocol-Version: 2026-07-28`, goes to the
 *   SDK's 2026-07-28 server ([MCP2026Adapter]) - which answers `server/discover`, and `-32022` with
 *   the versions it supports to any other version;
 * - any other to the stateless 2025 server ([MCP2025Adapter]), for the clients which `initialize`.
 *
 * Neither holds an MCP session (ADR 0021): every request is answered on its own, on any replica.
 * The tool list depends on the caller: the write tools are listed only when its write mode, resolved
 * for each request, allows writes (#2304).
 *
 * Only where `ontrack.config.extension.mcp.enabled` is true: elsewhere, there is no `/mcp` route,
 * nor any OAuth discovery metadata for it. Each request is then checked, before either SDK sees it:
 *
 * - the licence must have the `extension.ai` feature, or the request is not found (`404`);
 * - the caller - authenticated by the security of the API, an OIDC JWT or an `X-Ontrack-Token` -
 *   must hold [McpUse], or the request is forbidden (`403`).
 *
 * The tools run on the thread of the request, as the caller.
 */
@Configuration
@ConditionalOnProperty(name = [MCPConfigProperties.ENABLED], havingValue = "true")
class MCPServerConfiguration(
    private val aiLicense: AILicense,
    private val securityService: SecurityService,
    private val tools: MCPTools,
    private val requestStateCodec: MCPRequestStateCodec,
    private val envService: EnvService,
) {

    /**
     * Per request, as the caller: what the tools need to know of it, see [MCPTools.transportContext]
     */
    private fun transportContext(request: ServerRequest): McpTransportContext =
        McpTransportContext.create(tools.transportContext(request.headers().firstHeader(HttpHeaders.USER_AGENT)))

    // 2025

    @Bean
    fun mcpTransport(): WebMvcStatelessServerTransport =
        WebMvcStatelessServerTransport.builder()
            .jsonMapper(MCPJson.mapper)
            .messageEndpoint(MCP_PATH)
            .contextExtractor(::transportContext)
            .build()

    @Bean(destroyMethod = "close")
    fun mcpServer(transport: WebMvcStatelessServerTransport): McpStatelessSyncServer {
        val adapter = MCP2025Adapter(tools)
        return McpServer.sync(transport)
            .serverInfo(SERVER_NAME, envService.version.display)
            .instructions(MCPInstructions.INSTRUCTIONS)
            .jsonMapper(MCPJson.mapper)
            .capabilities(
                McpSchema.ServerCapabilities.builder()
                    // The tool list does not change during a request: no notification
                    .tools(false)
                    .resources(false, false)
                    .build()
            )
            // As the caller, on the thread of the request
            .immediateExecution(true)
            // The input is validated against the schemas by the tool layer
            .validateToolInputs(false)
            .tools(adapter.specifications())
            // The write tools, only when the mode of the caller allows writes
            .addToolFilter(adapter::isVisible)
            .resources(adapter.schemaResource())
            .build()
    }

    // 2026-07-28

    @Bean(destroyMethod = "closeGracefully")
    fun mcpModernServer(): ModernServer {
        val adapter = MCP2026Adapter(tools, requestStateCodec)
        return ModernServer.builder()
            .serverInfo(ModernSchema.Implementation.builder(SERVER_NAME, envService.version.display).build())
            .instructions(MCPInstructions.INSTRUCTIONS)
            .jsonMapper(MCPJson.mapper)
            .supportedVersions(listOf(MODERN_PROTOCOL_VERSION))
            .requestStateCodec(requestStateCodec)
            .feature(adapter.toolsFeature())
            .feature(adapter.resourcesFeature())
            .build()
    }

    @Bean
    fun mcpModernTransport(server: ModernServer): WebMvcModernServerTransport =
        WebMvcModernServerTransport.builder(server)
            .jsonMapper(MCPJson.mapper)
            .messageEndpoint(MCP_PATH)
            .contextExtractor(::transportContext)
            // As on 2025: no check of the Origin - the API is authenticated by its tokens only
            .httpHeaderValidator(NO_HEADER_VALIDATION)
            .build()

    /**
     * The route of the server, each request to the stack of its era, behind the checks of the
     * licence and of [McpUse].
     */
    @Bean
    fun mcpRouterFunction(
        transport: WebMvcStatelessServerTransport,
        @Suppress("unused") server: McpStatelessSyncServer,
        modernTransport: WebMvcModernServerTransport,
    ): RouterFunction<ServerResponse> {
        val legacy = transport.routerFunction
        val modern = modernTransport.routerFunction
        return RouterFunction<ServerResponse> { request ->
            if (isModern(request)) modern.route(request) else legacy.route(request)
        }.filter { request, next ->
            when {
                !aiLicense.aiEnabled -> ServerResponse.status(HttpStatus.NOT_FOUND).build()
                !securityService.isGlobalFunctionGranted(McpUse::class.java) ->
                    ServerResponse.status(HttpStatus.FORBIDDEN).build()

                else -> next.handle(request)
            }
        }
    }

    /**
     * The MCP server is a resource protected by the OIDC resource server of the API: its OAuth
     * metadata is published while the licence allows it.
     */
    @Bean
    fun mcpProtectedResource(): OAuthProtectedResource = object : OAuthProtectedResource {
        override val path: String = MCP_PATH
        override val available: Boolean get() = aiLicense.aiEnabled
    }

    companion object {
        /**
         * Path of the MCP server
         */
        const val MCP_PATH = "/mcp"

        /**
         * URI of the GraphQL schema resource
         */
        const val SCHEMA_URI = MCPTools.SCHEMA_URI

        /**
         * The protocol of the 2026-07-28 era
         */
        const val MODERN_PROTOCOL_VERSION = "2026-07-28"

        /**
         * Header naming the method of a 2026-07-28 request
         */
        const val HEADER_MCP_METHOD = "Mcp-Method"

        /**
         * Header of the protocol version
         */
        const val HEADER_PROTOCOL_VERSION = "MCP-Protocol-Version"

        private const val SERVER_NAME = "yontrack"

        private val NO_HEADER_VALIDATION = ServerHttpHeaderValidator { }

        /**
         * Whether a request is of the 2026-07-28 era
         */
        fun isModern(request: ServerRequest): Boolean =
            request.headers().firstHeader(HEADER_MCP_METHOD) != null ||
                    request.headers().firstHeader(HEADER_PROTOCOL_VERSION) == MODERN_PROTOCOL_VERSION
    }
}
