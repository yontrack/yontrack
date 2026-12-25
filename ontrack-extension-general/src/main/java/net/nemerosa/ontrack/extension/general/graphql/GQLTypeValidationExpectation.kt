package net.nemerosa.ontrack.extension.general.graphql

import graphql.Scalars.GraphQLInt
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.extension.general.ValidationExpectation
import net.nemerosa.ontrack.extension.general.ValidationExpectations.HISTORY_SIZE
import net.nemerosa.ontrack.extension.general.ValidationExpectations.LIMIT_MIN_BUILDS
import net.nemerosa.ontrack.graphql.support.GQLScalarLocalDateTime
import net.nemerosa.ontrack.graphql.schema.GQLType
import net.nemerosa.ontrack.graphql.schema.GQLTypeCache
import net.nemerosa.ontrack.graphql.support.*
import org.springframework.stereotype.Component

@Component
class GQLTypeValidationExpectation(
    private val structureService: StructureService,
) : GQLType {

    override val typeName: String get() = ValidationExpectation::class.java.simpleName

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLObjectType.newObject()
            .name(typeName)
            .description("Validation which a build is expected to get and which has not reported (running, waiting, stuck, scheduled or superseded)")
            .field {
                it.name(ValidationExpectation::validationStampId.name)
                    .description("ID of the validation stamp")
                    .type(GraphQLInt.toNotNull())
            }
            .enumField(ValidationExpectation::state, "Running, waiting, stuck, scheduled or superseded")
            .stringListField(
                ValidationExpectation::requiredBy,
                "Names of the auto-promoted levels requiring the validation stamp - empty when only the history expects it",
            )
            .intField(
                ValidationExpectation::historyRuns,
                "Number of the preceding builds (at most $HISTORY_SIZE) having a run of the validation stamp",
            )
            .intField(ValidationExpectation::historyBuilds, "Number of the preceding builds looked at (at most $HISTORY_SIZE)")
            .longField(
                ValidationExpectation::elapsedMinutes,
                "Minutes since the creation of the build - since the start of the validation when limitFrom is START or TIMEOUT, or for a re-run",
            )
            .longField(
                ValidationExpectation::limitMinutes,
                "Limit after which the validation is stuck, in minutes: the timeout set on the stamp, or learned from " +
                        "its history (limitFrom says which) - null without a timeout when fewer than $LIMIT_MIN_BUILDS builds have a run of it",
            )
            .intField(ValidationExpectation::limitBuilds, "Number of builds the limit is learned from - 0 for the timeout set on the stamp, but for a validation which only runs on a schedule on the latest build, which keeps the number of runs its typical duration is learned from")
            .intField(
                ValidationExpectation::missedScheduledRuns,
                "For a validation stamp with a schedule which already ran on the build, the number of scheduled " +
                        "runs missed since its last run - null otherwise",
            )
            .field {
                it.name(ValidationExpectation::nextExpectedRun.name)
                    .description(
                        "For a validation stamp with a schedule which already ran on the build, the first fire " +
                                "time of its schedule after its last run - null otherwise"
                    )
                    .type(GQLScalarLocalDateTime.INSTANCE)
            }
            .enumField(ValidationExpectation::stuckReason, "Why the validation is stuck - null when it is not")
            .dateField(
                ValidationExpectation::scheduledRun.name,
                "For a validation stamp which only runs on a schedule, on the latest build of the branch: the " +
                        "scheduled run the build waits for, the first fire time of the schedule after the creation of the build",
            )
            .dateField(
                ValidationExpectation::nextRun.name,
                "For a validation stamp which only runs on a schedule, on the latest build of the branch: the " +
                        "next fire time of the schedule",
            )
            .longField(
                ValidationExpectation::typicalDurationMinutes,
                "For a validation stamp which only runs on a schedule, on the latest build of the branch: the " +
                        "median time between a scheduled run starting and reporting, in minutes - null when fewer " +
                        "than $LIMIT_MIN_BUILDS runs",
            )
            .field {
                it.name(ValidationExpectation::supersededByBuildName.name)
                    .description("For a superseded validation, the name of the nearest newer build having a run of the stamp - null when none has one yet")
                    .type(graphql.Scalars.GraphQLString)
            }
            .field {
                it.name("supersededBy")
                    .description("For a superseded validation, the nearest newer build having a run of the stamp - null when none has one yet")
                    .type(GraphQLTypeReference("Build"))
                    .dataFetcher { env ->
                        env.getSource<ValidationExpectation>()!!.supersededByBuildId
                            ?.let { id -> structureService.findBuildByID(ID.of(id)) }
                    }
            }
            .field {
                it.name("lastRun")
                    .description(
                        "For a validation stamp which only runs on a schedule, on the latest build of the branch, and " +
                                "which the latest build waits for: its last run on the branch - null otherwise"
                    )
                    .type(GraphQLTypeReference("ValidationRun"))
                    .dataFetcher { env ->
                        val expectation = env.getSource<ValidationExpectation>()!!
                        expectation.lastRunBuildId?.let { buildId ->
                            structureService.getValidationRunsForBuildAndValidationStamp(
                                ID.of(buildId),
                                ID.of(expectation.validationStampId),
                                0,
                                1,
                            ).firstOrNull()
                        }
                    }
            }
            // Starts reported by the pipelines (#2291)
            .dateField(
                ValidationExpectation::startedAt.name,
                "When the pipeline reported the validation as started - null when it did not, or when the stamp reported since",
            )
            .field {
                it.name(ValidationExpectation::startUrl.name)
                    .description("Link to the pipeline run, given with the start")
                    .type(graphql.Scalars.GraphQLString)
            }
            .booleanField(
                ValidationExpectation::rerun,
                "A re-run: a start after the last run of the validation stamp on the build, whose result the cell keeps",
            )
            .enumField(
                ValidationExpectation::limitFrom,
                "Which rule gave the limit: the timeout set on the stamp (TIMEOUT), learned from the starts (START) or from the creation of the builds (BUILD) - for a validation which only runs on a schedule on the latest build, TIMEOUT when its stamp has one, null otherwise",
            )
            .build()

    private fun GraphQLObjectType.Builder.dateField(name: String, description: String): GraphQLObjectType.Builder =
        field {
            it.name(name).description(description).type(GQLScalarLocalDateTime.INSTANCE)
        }
}
