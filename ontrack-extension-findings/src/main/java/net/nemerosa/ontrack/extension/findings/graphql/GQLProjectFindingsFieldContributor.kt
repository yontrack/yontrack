package net.nemerosa.ontrack.extension.findings.graphql

import graphql.Scalars.GraphQLString
import graphql.schema.GraphQLArgument
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.query.FindingQueryService
import net.nemerosa.ontrack.extension.findings.query.FindingSort
import net.nemerosa.ontrack.extension.findings.query.FindingsSummary
import net.nemerosa.ontrack.graphql.schema.GQLProjectEntityFieldContributor
import net.nemerosa.ontrack.graphql.schema.GQLTypeCache
import net.nemerosa.ontrack.graphql.support.listType
import net.nemerosa.ontrack.graphql.support.pagination.GQLPaginatedListFactory
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import org.springframework.stereotype.Component

/**
 * `Project.findings(filter)`: the security findings of a project, paginated, and
 * `Project.findingsSummary`: their summary, for the Security section of the project page.
 */
@Component
class GQLProjectFindingsFieldContributor(
    private val findingQueryService: FindingQueryService,
    private val paginatedListFactory: GQLPaginatedListFactory,
    private val gqlInputFindingFilter: GQLInputFindingFilter,
) : GQLProjectEntityFieldContributor {

    override fun getFields(
        projectEntityClass: Class<out ProjectEntity>,
        projectEntityType: ProjectEntityType,
    ): List<GraphQLFieldDefinition>? = if (projectEntityType == ProjectEntityType.PROJECT) {
        listOf(
            paginatedListFactory.createPaginatedField<Project, Finding>(
                cache = GQLTypeCache(),
                fieldName = "findings",
                fieldDescription = "Security findings of the project, by default the most severe first, then the most recently seen. " +
                        "The findings exposed only on branches which do not count — outside the branch model, or disabled — are left out, unless the filter asks for one of these branches. " +
                        "Empty for a user who is not granted the view of the findings of the project.",
                itemType = GQLTypeFinding.FINDING,
                arguments = listOf(
                    GraphQLArgument.newArgument()
                        .name(ARG_FILTER)
                        .description("Filter on the findings")
                        .type(gqlInputFindingFilter.typeRef)
                        .build(),
                    GraphQLArgument.newArgument()
                        .name(ARG_SORT)
                        .description("Order of the findings, applied before the page is cut. DEFAULT when not given.")
                        .type(GraphQLTypeReference(FindingSort::class.java.simpleName))
                        .build(),
                ),
                itemPaginatedListProvider = { env, project, offset, size ->
                    val filter = gqlInputFindingFilter.convert(env.getArgument<Any>(ARG_FILTER))
                    val sort = env.getArgument<Any>(ARG_SORT)?.let { FindingSort.valueOf(it.toString()) }
                        ?: FindingSort.DEFAULT
                    findingQueryService.getProjectFindings(project, filter, offset, size, sort)
                }
            ),
            GraphQLFieldDefinition.newFieldDefinition()
                .name("findingsSummary")
                .description(
                    "Summary of the security findings of the project: its open findings by severity, and their exposure per branch. " +
                            "Null for a user who is not granted the view of the findings of the project."
                )
                .type(GraphQLTypeReference(FindingsSummary::class.java.simpleName))
                .dataFetcher { env ->
                    val project: Project = env.getSource()!!
                    findingQueryService.getProjectFindingsSummary(project)
                }
                .build(),
            GraphQLFieldDefinition.newFieldDefinition()
                .name("findingComponents")
                .description(
                    "Components of the scans which observed the security findings of the project, on its enabled branches, distinct and sorted. " +
                            "Read from the observations still kept: the purge of a build takes the components of its scans with it. " +
                            "Empty for a project without any tagged scan, and for a user who is not granted the view of its findings."
                )
                .type(listType(GraphQLString))
                .dataFetcher { env ->
                    val project: Project = env.getSource()!!
                    findingQueryService.getProjectFindingComponents(project)
                }
                .build(),
        )
    } else {
        null
    }

    companion object {
        const val ARG_FILTER = "filter"
        const val ARG_SORT = "sort"
    }
}
