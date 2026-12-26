package net.nemerosa.ontrack.extension.findings.graphql

import graphql.Scalars.GraphQLBoolean
import graphql.Scalars.GraphQLString
import graphql.schema.DataFetchingEnvironment
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.extension.findings.query.BuildFinding
import net.nemerosa.ontrack.graphql.schema.GQLType
import net.nemerosa.ontrack.graphql.schema.GQLTypeCache
import net.nemerosa.ontrack.graphql.support.listType
import org.springframework.stereotype.Component

/**
 * One consolidated finding of a build.
 */
@Component
class GQLTypeBuildFinding(
    private val gqlTypeFinding: GQLTypeFinding,
    private val gqlTypeFindingAcceptance: GQLTypeFindingAcceptance,
    private val gqlTypeFindingObservation: GQLTypeFindingObservation,
) : GQLType {

    override val typeName: String get() = BUILD_FINDING

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLObjectType.newObject()
            .name(typeName)
            .description(
                "One security finding of a build, consolidated over the latest runs of the security-findings " +
                        "validation stamps of the build which reported it. When these observations disagree, the " +
                        "severity, the versions and the acceptance are the ones of the observation having the highest severity."
            )
            .field {
                it.name(BuildFinding::finding.name)
                    .description("Finding")
                    .type(GraphQLNonNull(gqlTypeFinding.typeRef))
                    .dataFetcher { env -> env.row.finding }
            }
            .field {
                it.name(BuildFinding::severity.name)
                    .description("Highest severity among the observations of the finding in the build")
                    .type(GraphQLNonNull(GraphQLTypeReference(FindingSeverity::class.java.simpleName)))
                    .dataFetcher { env -> env.row.severity }
            }
            .field {
                it.name(BuildFinding::rawSeverity.name)
                    .description("Severity as the scanner gave it, in the observation having the highest severity")
                    .type(GraphQLString)
                    .dataFetcher { env -> env.row.rawSeverity }
            }
            .field {
                it.name(BuildFinding::installedVersion.name)
                    .description("Version of the component in which the finding was observed, from the observation having the highest severity")
                    .type(GraphQLString)
                    .dataFetcher { env -> env.row.installedVersion }
            }
            .field {
                it.name(BuildFinding::fixedVersion.name)
                    .description("Version of the component fixing the finding, if any, from the observation having the highest severity")
                    .type(GraphQLString)
                    .dataFetcher { env -> env.row.fixedVersion }
            }
            .field {
                it.name(BuildFinding::acceptance.name)
                    .description("Acceptance of the finding, if any, from the observation having the highest severity")
                    .type(gqlTypeFindingAcceptance.typeRef)
                    .dataFetcher { env -> env.row.acceptance }
            }
            .field {
                it.name(BuildFinding::stateOnBranch.name)
                    .description(
                        "State of the finding on the branch of the build, its exposure rolled up over the stamps of " +
                                "the branch, whether the branch counts for the project or not. Null without any exposure there."
                    )
                    .type(GraphQLTypeReference(FindingState::class.java.simpleName))
                    .dataFetcher { env -> env.row.stateOnBranch }
            }
            .field {
                it.name(BuildFinding::new.name)
                    .description(
                        "Whether the finding is new in this build: for every stamp reporting it, the latest scan of " +
                                "this stamp on the previous build of the branch having a scan of it - a run carrying findings " +
                                "data, a plain validation of the stamp not being a scan - did not report it. " +
                                "A stamp without any earlier scan on the branch makes its findings new."
                    )
                    .type(GraphQLNonNull(GraphQLBoolean))
                    .dataFetcher { env -> env.row.new }
            }
            .field {
                it.name(BuildFinding::components.name)
                    .description(
                        "Components of the scans of the build which reported the finding, distinct and sorted. " +
                                "Empty when these scans were all untagged."
                    )
                    .type(listType(GraphQLString))
                    .dataFetcher { env -> env.row.components }
            }
            .field {
                it.name(BuildFinding::observations.name)
                    .description(
                        "Observations of the finding in the build, one per reporting stamp (its latest run), " +
                                "ordered by stamp name"
                    )
                    .type(listType(gqlTypeFindingObservation.typeRef))
                    .dataFetcher { env -> env.row.observations }
            }
            .build()

    private val DataFetchingEnvironment.row: BuildFinding
        get() = getSource()!!

    companion object {
        const val BUILD_FINDING = "BuildFinding"
    }
}
