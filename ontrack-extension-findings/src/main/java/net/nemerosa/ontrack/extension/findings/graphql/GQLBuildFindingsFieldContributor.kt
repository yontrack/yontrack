package net.nemerosa.ontrack.extension.findings.graphql

import graphql.schema.GraphQLArgument
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLTypeReference
import graphql.schema.DataFetchingEnvironment
import net.nemerosa.ontrack.extension.findings.query.BuildFinding
import net.nemerosa.ontrack.extension.findings.query.BuildFindingsScans
import net.nemerosa.ontrack.extension.findings.query.BuildFindingsSummary
import net.nemerosa.ontrack.extension.findings.query.FindingQueryService
import net.nemerosa.ontrack.graphql.schema.GQLProjectEntityFieldContributor
import net.nemerosa.ontrack.graphql.schema.GQLTypeCache
import net.nemerosa.ontrack.graphql.support.pagination.GQLPaginatedListFactory
import net.nemerosa.ontrack.model.pagination.PaginatedList
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import org.springframework.stereotype.Component
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.jvm.optionals.getOrNull

/**
 * `Build.findingsSummary` and `Build.findings(filter)`: the consolidated security findings of a
 * build, for its Findings card and its findings page.
 */
@Component
class GQLBuildFindingsFieldContributor(
    private val findingQueryService: FindingQueryService,
    private val paginatedListFactory: GQLPaginatedListFactory,
    private val gqlInputBuildFindingFilter: GQLInputBuildFindingFilter,
) : GQLProjectEntityFieldContributor {

    override fun getFields(
        projectEntityClass: Class<out ProjectEntity>,
        projectEntityType: ProjectEntityType,
    ): List<GraphQLFieldDefinition>? = if (projectEntityType == ProjectEntityType.BUILD) {
        listOf(
            GraphQLFieldDefinition.newFieldDefinition()
                .name("findingsSummary")
                .description(
                    "Summary of the security findings of the build: the findings reported by the latest run of each of " +
                            "its security-findings validation stamps, by severity, and the number of new ones. " +
                            "Null for a user who is not granted the view of the findings of the project, and for a build " +
                            "without any run of a security-findings validation stamp."
                )
                .type(GraphQLTypeReference(BuildFindingsSummary::class.java.simpleName))
                .dataFetcher { env ->
                    val build: Build = env.getSource()!!
                    buildFindingsScans(env, build)?.let { findingQueryService.getBuildFindingsSummary(it) }
                }
                .build(),
            paginatedListFactory.createPaginatedField<Build, BuildFinding>(
                cache = GQLTypeCache(),
                fieldName = "findings",
                fieldDescription = "Security findings of the build, one per finding whatever the number of security-findings " +
                        "validation stamps which reported it in their latest run on the build: the highest severity first, " +
                        "then the new findings, then by external ID. " +
                        "A build on a disabled branch, or on a branch outside the branch model, still lists its findings. " +
                        "Empty for a user who is not granted the view of the findings of the project.",
                itemType = GQLTypeBuildFinding.BUILD_FINDING,
                arguments = listOf(
                    GraphQLArgument.newArgument()
                        .name(ARG_FILTER)
                        .description("Filter on the findings of the build, applied before the page is cut")
                        .type(gqlInputBuildFindingFilter.typeRef)
                        .build(),
                ),
                itemPaginatedListProvider = { env, build, offset, size ->
                    val filter = gqlInputBuildFindingFilter.convert(env.getArgument<Any>(ARG_FILTER))
                    buildFindingsScans(env, build)
                        ?.let { findingQueryService.getBuildFindings(it, filter, offset, size) }
                        ?: PaginatedList.empty()
                }
            ),
        )
    } else {
        null
    }

    /**
     * The scans of a build, consolidated once per GraphQL request: the build page asks for the
     * summary and for the new findings in one request, and probes the summary in another one.
     */
    private fun buildFindingsScans(env: DataFetchingEnvironment, build: Build): BuildFindingsScans? {
        val cache = env.graphQlContext.computeIfAbsent(CONTEXT_SCANS) {
            ConcurrentHashMap<Int, Optional<BuildFindingsScans>>()
        }!!
        return cache.computeIfAbsent(build.id()) {
            Optional.ofNullable(findingQueryService.getBuildFindingsScans(build))
        }.getOrNull()
    }

    companion object {
        const val ARG_FILTER = "filter"

        private const val CONTEXT_SCANS = "findings.buildFindingsScans"
    }
}
