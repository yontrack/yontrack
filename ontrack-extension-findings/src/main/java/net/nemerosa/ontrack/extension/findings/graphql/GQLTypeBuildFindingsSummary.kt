package net.nemerosa.ontrack.extension.findings.graphql

import graphql.Scalars.GraphQLBoolean
import graphql.Scalars.GraphQLInt
import graphql.schema.GraphQLList
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.extension.findings.query.BuildFindingsSummary
import net.nemerosa.ontrack.graphql.schema.GQLType
import net.nemerosa.ontrack.graphql.schema.GQLTypeBuild
import net.nemerosa.ontrack.graphql.schema.GQLTypeCache
import net.nemerosa.ontrack.graphql.schema.GQLTypeValidationRun
import org.springframework.stereotype.Component

/**
 * Summary of the consolidated findings of a build.
 */
@Component
class GQLTypeBuildFindingsSummary : GQLType {

    override val typeName: String get() = BuildFindingsSummary::class.java.simpleName

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLObjectType.newObject()
            .name(typeName)
            .description(
                "Summary of the security findings of a build: the findings reported by the latest run of each of its " +
                        "security-findings validation stamps, whatever its status, one per finding whatever the number " +
                        "of stamps which reported it. Every count is by the highest severity among the observations of the build."
            )
            .field {
                it.name(BuildFindingsSummary::count.name)
                    .description("Number of findings of the build")
                    .type(GraphQLNonNull(GraphQLInt))
            }
            .field {
                it.name(BuildFindingsSummary::bySeverity.name)
                    .description(
                        "All the findings of the build by their highest severity among its observations, whatever " +
                                "their state - open, accepted or resolved -, every severity present, the most severe first"
                    )
                    .type(GQLTypeFindingsSummary.severityCountListType)
                    .dataFetcher { env ->
                        with(GQLTypeFindingsSummary) {
                            env.getSource<BuildFindingsSummary>()!!.bySeverity.toSeverityCounts()
                        }
                    }
            }
            .field {
                it.name(BuildFindingsSummary::newCount.name)
                    .description(
                        "Number of findings new in this build: for every stamp reporting them, not reported by the " +
                                "latest scan of this stamp on the previous build of the branch having a scan of it - a run " +
                                "carrying findings data, a plain validation of the stamp not being a scan"
                    )
                    .type(GraphQLNonNull(GraphQLInt))
            }
            .field {
                it.name(BuildFindingsSummary::previousBuild.name)
                    .description(
                        "The previous build of the branch every scanned stamp compared with to tell the new findings, " +
                                "when they all compared with the same one. Null when they compared with different builds, " +
                                "or when one of them has no earlier scan on the branch - see hasPreviousScans."
                    )
                    .type(GraphQLTypeReference(GQLTypeBuild.BUILD))
            }
            .field {
                it.name(BuildFindingsSummary::hasPreviousScans.name)
                    .description(
                        "Whether one of the scanned stamps at least has an earlier scan on the branch: " +
                                "false when all the findings of the build are new because nothing was scanned before"
                    )
                    .type(GraphQLNonNull(GraphQLBoolean))
            }
            .field {
                it.name(BuildFindingsSummary::scans.name)
                    .description("Latest run of each security-findings validation stamp of the build, ordered by stamp name")
                    .type(
                        GraphQLNonNull(
                            GraphQLList(GraphQLNonNull(GraphQLTypeReference(GQLTypeValidationRun.VALIDATION_RUN)))
                        )
                    )
            }
            .build()
}
