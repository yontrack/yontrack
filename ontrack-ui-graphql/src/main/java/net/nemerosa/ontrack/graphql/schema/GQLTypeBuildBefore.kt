package net.nemerosa.ontrack.graphql.schema

import graphql.Scalars.GraphQLInt
import graphql.Scalars.GraphQLString
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.model.structure.BuildBefore
import org.springframework.stereotype.Component

/**
 * The last build before a given one, on its branch, which matches a filter.
 */
@Component
class GQLTypeBuildBefore : GQLType {

    override val typeName: String get() = BuildBefore::class.java.simpleName

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLObjectType.newObject()
            .name(typeName)
            .description("The last build before a given one, on its branch and in build order, which matches a build filter.")
            .field {
                it.name(BuildBefore::build.name)
                    .description("Matching build, null when none matches or when the filter cannot apply")
                    .type(GraphQLTypeReference(GQLTypeBuild.BUILD))
            }
            .field {
                it.name(BuildBefore::distance.name)
                    .description("Number of builds from the matching build to the given one: 1 for the previous build. Null when there is no matching build.")
                    .type(GraphQLInt)
            }
            .field {
                it.name(BuildBefore::error.name)
                    .description("Why the filter cannot apply on the branch, null when it can")
                    .type(GraphQLString)
            }
            .build()
}
