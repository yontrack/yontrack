package net.nemerosa.ontrack.graphql.schema

import graphql.Scalars.GraphQLString
import graphql.schema.GraphQLObjectType
import org.springframework.stereotype.Component

/**
 * Description of a [net.nemerosa.ontrack.model.extension.ExtensionFeatureDescription].
 */
@Component
class GQLTypeExtensionFeatureDescription : GQLType {

    companion object {
        const val EXTENSION_FEATURE_DESCRIPTION = "ExtensionFeatureDescription"
    }

    override val typeName: String = EXTENSION_FEATURE_DESCRIPTION

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLObjectType.newObject()
            .name(EXTENSION_FEATURE_DESCRIPTION)
            .field { f ->
                f.name("id")
                    .description("Feature ID")
                    .type(GraphQLString)
            }
            .field { f ->
                f.name("name")
                    .description("Feature name")
                    .type(GraphQLString)
            }
            .field { f ->
                f.name("description")
                    .description("Feature description")
                    .type(GraphQLString)
            }
            .field { f ->
                f.name("version")
                    .description("Feature version")
                    .type(GraphQLString)
            }
            // OK
            .build()

}
