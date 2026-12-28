package net.nemerosa.ontrack.extension.mcp.oauth.graphql

import graphql.Scalars.GraphQLString
import graphql.schema.DataFetcher
import graphql.schema.GraphQLArgument
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLList
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLOutputType
import graphql.schema.GraphQLTypeReference
import graphql.Scalars.GraphQLInt
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthGrantRecord
import net.nemerosa.ontrack.extension.mcp.oauth.MCPOAuthService
import net.nemerosa.ontrack.graphql.schema.GQLRootQuery
import net.nemerosa.ontrack.graphql.schema.GQLType
import net.nemerosa.ontrack.graphql.schema.GQLTypeAccount
import net.nemerosa.ontrack.graphql.schema.GQLTypeCache
import net.nemerosa.ontrack.graphql.support.GQLScalarLocalDateTime
import org.springframework.stereotype.Component

/**
 * `MCPOAuthGrant`: a client authorized by an account (#2314). Defined here rather than in
 * `extension-mcp.graphqls`, for it uses the `Account` type and the `LocalDateTime` scalar; its
 * client is the `MCPOAuthClient` type of the SDL.
 */
@Component
class GQLTypeMCPOAuthGrant : GQLType {

    override val typeName: String = MCP_OAUTH_GRANT

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLObjectType.newObject()
            .name(MCP_OAUTH_GRANT)
            .description("Client authorized by an account to use the MCP server as them (remembered consent)")
            .field(field("id", "ID of the grant (UUID)", GraphQLNonNull(GraphQLString)) { it.grant.id })
            .field(field("client", null, GraphQLNonNull(GraphQLTypeReference(MCP_OAUTH_CLIENT))) { it.client })
            .field(field("redirectUri", null, GraphQLNonNull(GraphQLString)) { it.grant.redirectUri })
            .field(
                field("account", "Account which authorized the client", GraphQLNonNull(GraphQLTypeReference(GQLTypeAccount.ACCOUNT))) {
                    it.account
                }
            )
            .field(
                field("createdAt", "Creation, ISO 8601 UTC", GraphQLNonNull(GQLScalarLocalDateTime.INSTANCE)) {
                    it.grant.created
                }
            )
            .field(
                field("lastUsedAt", "Last use on /mcp, at most 5 minutes off; null if never used", GQLScalarLocalDateTime.INSTANCE) {
                    it.grant.lastUsed
                }
            )
            .build()

    private fun field(
        name: String,
        description: String?,
        type: GraphQLOutputType,
        fetcher: (MCPOAuthGrantRecord) -> Any?,
    ): GraphQLFieldDefinition =
        GraphQLFieldDefinition.newFieldDefinition()
            .name(name)
            .apply { description?.let { description(it) } }
            .type(type)
            .dataFetcher(DataFetcher { env -> fetcher(env.getSource<MCPOAuthGrantRecord>()!!) })
            .build()

    companion object {
        const val MCP_OAUTH_GRANT = "MCPOAuthGrant"

        /** Defined in `extension-mcp.graphqls` */
        const val MCP_OAUTH_CLIENT = "MCPOAuthClient"
    }
}

/**
 * `mcpOAuthGrants(accountId: Int)`: the live grants of the current user, or of an account for an
 * administrator.
 */
@Component
class GQLRootQueryMCPOAuthGrants(
    private val mcpOAuthService: MCPOAuthService,
) : GQLRootQuery {

    override fun getFieldDefinition(): GraphQLFieldDefinition =
        GraphQLFieldDefinition.newFieldDefinition()
            .name("mcpOAuthGrants")
            .description("Live grants of the current user - or of the account `accountId`, for an administrator (account management)")
            .argument(
                GraphQLArgument.newArgument()
                    .name(ACCOUNT_ID)
                    .type(GraphQLInt)
                    .build()
            )
            .type(
                GraphQLNonNull(
                    GraphQLList(GraphQLNonNull(GraphQLTypeReference(GQLTypeMCPOAuthGrant.MCP_OAUTH_GRANT)))
                )
            )
            .dataFetcher { env ->
                mcpOAuthService.getGrants(env.getArgument<Int>(ACCOUNT_ID))
            }
            .build()

    companion object {
        private const val ACCOUNT_ID = "accountId"
    }
}
