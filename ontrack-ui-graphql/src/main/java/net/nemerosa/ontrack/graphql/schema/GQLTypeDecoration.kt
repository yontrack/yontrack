package net.nemerosa.ontrack.graphql.schema

import graphql.Scalars.GraphQLString
import graphql.schema.GraphQLFieldDefinition.newFieldDefinition
import graphql.schema.GraphQLObjectType
import net.nemerosa.ontrack.graphql.support.GQLScalarJSON
import org.springframework.stereotype.Component

/**
 * Description of a [net.nemerosa.ontrack.model.structure.Decoration].
 */
@Component
class GQLTypeDecoration(
    private val extensionFeatureDescription: GQLTypeExtensionFeatureDescription,
) : GQLType {

    companion object {
        const val DECORATION = "Decoration"
    }

    override val typeName: String = DECORATION

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLObjectType.newObject()
            .name(DECORATION)
            // Type
            .field(
                newFieldDefinition()
                    .name("decorationType")
                    .description("Decoration type")
                    .type(GraphQLString)
                    .build()
            )
            // Value
            .field(
                newFieldDefinition()
                    .name("data")
                    .description("JSON representation of the decoration data")
                    .type(GQLScalarJSON.INSTANCE)
                    .build()
            )
            // Error
            .field(
                newFieldDefinition()
                    .name("error")
                    .description("Any error message associated with the decoration")
                    .type(GraphQLString)
                    .build()
            )
            // Feature
            .field { f ->
                f.name("feature")
                    .description("Extension feature")
                    .type(extensionFeatureDescription.typeRef)
            }
            // OK
            .build()

}
