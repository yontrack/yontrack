package net.nemerosa.ontrack.graphql.schema

import graphql.schema.GraphQLArgument
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.BuildBeforeService
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.StandardBuildFilterData
import org.springframework.stereotype.Component

/**
 * `Build.lastBuildBefore(filter)`: the reference build of a change log "since" a filter.
 */
@Component
class GQLBuildLastBuildBeforeFieldContributor(
    private val inputBuildStandardFilter: GQLInputBuildStandardFilter,
    private val buildBeforeService: BuildBeforeService,
) : GQLProjectEntityFieldContributor {

    override fun getFields(
        projectEntityClass: Class<out ProjectEntity>,
        projectEntityType: ProjectEntityType
    ): List<GraphQLFieldDefinition>? =
        if (projectEntityType == ProjectEntityType.BUILD) {
            listOf(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name("lastBuildBefore")
                    .description(
                        "The last build before this one, on its branch and in build order, which matches a build filter. " +
                                "The `count` of the filter is ignored, and a `since*` criterion makes it not applicable. " +
                                "An empty filter gives the previous build."
                    )
                    .argument(
                        GraphQLArgument.newArgument()
                            .name(ARG_FILTER)
                            .description("Build filter, applied on the branch of this build")
                            .type(GraphQLNonNull(inputBuildStandardFilter.typeRef))
                    )
                    .type(GraphQLNonNull(GraphQLTypeReference("BuildBefore")))
                    .dataFetcher { env ->
                        val build: Build = env.getSource()!!
                        val filter = inputBuildStandardFilter.convert(env.getArgument(ARG_FILTER)).data as StandardBuildFilterData
                        buildBeforeService.lastBuildBefore(build, filter)
                    }
                    .build()
            )
        } else {
            null
        }

    private companion object {
        const val ARG_FILTER = "filter"
    }
}
