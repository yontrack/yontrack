package net.nemerosa.ontrack.extension.findings.graphql

import graphql.schema.GraphQLInputType
import graphql.schema.GraphQLType
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.extension.findings.query.BuildFindingFilter
import net.nemerosa.ontrack.graphql.schema.GQLInputType
import net.nemerosa.ontrack.graphql.support.GraphQLBeanConverter
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import org.springframework.stereotype.Component

/**
 * `BuildFindingFilter`: filter on the consolidated findings of a build.
 */
@Component
class GQLInputBuildFindingFilter : GQLInputType<BuildFindingFilter> {

    override fun createInputType(dictionary: MutableSet<GraphQLType>): GraphQLInputType =
        GraphQLBeanConverter.asInputType(
            type = BuildFindingFilter::class,
            dictionary = dictionary,
        )

    override fun convert(argument: Any?): BuildFindingFilter =
        argument?.asJson()?.parse() ?: BuildFindingFilter()

    override val typeRef: GraphQLTypeReference get() = GraphQLTypeReference(BuildFindingFilter::class.java.simpleName)
}
