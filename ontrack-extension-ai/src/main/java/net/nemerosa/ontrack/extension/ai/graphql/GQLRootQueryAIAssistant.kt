package net.nemerosa.ontrack.extension.ai.graphql

import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.extension.ai.AIAssistantAvailability
import net.nemerosa.ontrack.extension.ai.AIService
import net.nemerosa.ontrack.graphql.schema.GQLRootQuery
import net.nemerosa.ontrack.graphql.schema.GQLType
import net.nemerosa.ontrack.graphql.schema.GQLTypeCache
import net.nemerosa.ontrack.graphql.support.GraphQLBeanConverter
import net.nemerosa.ontrack.model.annotations.getAPITypeName
import org.springframework.stereotype.Component

/**
 * `AIAssistantAvailability` type.
 */
@Component
class GQLTypeAIAssistantAvailability : GQLType {

    override val typeName: String get() = getAPITypeName(AIAssistantAvailability::class)

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLBeanConverter.asObjectType(AIAssistantAvailability::class, cache)
}

/**
 * `aiAssistant` - whether the AI assistant is available to the current user, and which models are
 * listed. Never the endpoint nor the credentials of the provider.
 */
@Component
class GQLRootQueryAIAssistant(
    private val gqlTypeAIAssistantAvailability: GQLTypeAIAssistantAvailability,
    private val aiService: AIService,
) : GQLRootQuery {

    override fun getFieldDefinition(): GraphQLFieldDefinition =
        GraphQLFieldDefinition.newFieldDefinition()
            .name("aiAssistant")
            .description(
                "Whether the AI assistant is available to the current user - enabled by the deployer " +
                        "allowed by the licence, and the user holds the AssistantUse function - and which models are listed."
            )
            .type(GraphQLNonNull(GraphQLTypeReference(gqlTypeAIAssistantAvailability.typeName)))
            .dataFetcher { aiService.getAvailability() }
            .build()
}
