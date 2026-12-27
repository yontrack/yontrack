package net.nemerosa.ontrack.extension.mcp

import graphql.schema.idl.SchemaPrinter
import io.modelcontextprotocol.common.McpTransportContext
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper
import io.modelcontextprotocol.server.McpServer
import io.modelcontextprotocol.server.McpStatelessServerFeatures
import io.modelcontextprotocol.server.McpStatelessSyncServer
import io.modelcontextprotocol.spec.McpSchema
import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.agent.AgentWriteModeService
import net.nemerosa.ontrack.extension.ai.license.AILicense
import net.nemerosa.ontrack.extension.ai.tool.core.GraphQLSchemaReader
import net.nemerosa.ontrack.extension.mcp.security.McpUse
import net.nemerosa.ontrack.model.security.OAuthProtectedResource
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.support.EnvService
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.servlet.function.RouterFunction
import org.springframework.web.servlet.function.ServerResponse
import tools.jackson.databind.json.JsonMapper

/**
 * The MCP server (ADR 0026): the official MCP Java SDK, as a **stateless** server on the WebMVC
 * Streamable HTTP transport, at `POST /mcp`. No MCP session is held by a replica (ADR 0021): every
 * request is answered on its own. The tool list depends on the caller: the write tools are listed
 * only when its write mode, resolved for each request, allows writes (#2304).
 *
 * Only where `ontrack.config.extension.mcp.enabled` is true: elsewhere, there is no `/mcp` route,
 * nor any OAuth discovery metadata for it. Each request is then checked, before the SDK sees it:
 *
 * - the licence must have the `extension.ai` feature, or the request is not found (`404`);
 * - the caller - authenticated by the security of the API, an OIDC JWT or an `X-Ontrack-Token` -
 *   must hold [McpUse], or the request is forbidden (`403`).
 *
 * The tools run on the thread of the request ([immediate execution][McpServer.StatelessSyncSpecification.immediateExecution]),
 * as the caller.
 */
@Configuration
@ConditionalOnProperty(name = [MCPConfigProperties.ENABLED], havingValue = "true")
class MCPServerConfiguration(
    private val aiLicense: AILicense,
    private val securityService: SecurityService,
    private val toolAdapter: MCPToolAdapter,
    private val schemaReader: GraphQLSchemaReader,
    private val envService: EnvService,
    private val writeModeService: AgentWriteModeService,
) {

    private val jsonMapper = JacksonMcpJsonMapper(JsonMapper.builder().build())

    @Bean
    fun mcpTransport(): WebMvcStatelessServerTransport =
        WebMvcStatelessServerTransport.builder()
            .jsonMapper(jsonMapper)
            .messageEndpoint(MCP_PATH)
            // Per request, as the caller: its write mode, for the tool list, and its client
            .contextExtractor { request ->
                McpTransportContext.create(
                    buildMap {
                        put(MCPToolAdapter.CONTEXT_WRITE_MODE, writeModeService.getEffectiveMode(AgentChannel.MCP))
                        request.headers().firstHeader(HttpHeaders.USER_AGENT)?.let {
                            put(MCPToolAdapter.CONTEXT_CLIENT_NAME, it)
                        }
                    }
                )
            }
            .build()

    @Bean(destroyMethod = "close")
    fun mcpServer(transport: WebMvcStatelessServerTransport): McpStatelessSyncServer =
        McpServer.sync(transport)
            .serverInfo("yontrack", envService.version.display)
            .instructions(MCPInstructions.INSTRUCTIONS)
            .jsonMapper(jsonMapper)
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
            .tools(toolAdapter.specifications())
            // The write tools, only when the mode of the caller allows writes
            .addToolFilter(toolAdapter::isVisible)
            .resources(schemaResource())
            .build()

    /**
     * The route of the server, behind the checks of the licence and of [McpUse].
     */
    @Bean
    fun mcpRouterFunction(
        transport: WebMvcStatelessServerTransport,
        @Suppress("unused") server: McpStatelessSyncServer,
    ): RouterFunction<ServerResponse> =
        transport.routerFunction.filter { request, next ->
            when {
                !aiLicense.aiEnabled -> ServerResponse.status(HttpStatus.NOT_FOUND).build()
                !securityService.isGlobalFunctionGranted(McpUse::class.java) ->
                    ServerResponse.status(HttpStatus.FORBIDDEN).build()

                else -> next.handle(request)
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

    /**
     * `yontrack://schema`: the GraphQL SDL of the running instance, with its extensions.
     */
    private fun schemaResource() = McpStatelessServerFeatures.SyncResourceSpecification(
        McpSchema.Resource.builder()
            .uri(SCHEMA_URI)
            .name("yontrack-schema")
            .description("GraphQL schema (SDL) of this Yontrack instance, to write queries for graphql_query")
            .mimeType("text/plain")
            .build()
    ) { _, request ->
        McpSchema.ReadResourceResult(
            listOf(
                McpSchema.TextResourceContents(request.uri(), "text/plain", SchemaPrinter().print(schemaReader.schema))
            )
        )
    }

    companion object {
        /**
         * Path of the MCP server
         */
        const val MCP_PATH = "/mcp"

        /**
         * URI of the GraphQL schema resource
         */
        const val SCHEMA_URI = "yontrack://schema"
    }
}
