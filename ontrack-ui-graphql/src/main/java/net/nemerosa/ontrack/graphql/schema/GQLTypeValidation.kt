package net.nemerosa.ontrack.graphql.schema

import graphql.Scalars
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.graphql.support.listType
import net.nemerosa.ontrack.model.structure.ValidationRun
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import net.nemerosa.ontrack.model.structure.ValidationRunStatusService
import net.nemerosa.ontrack.model.structure.ValidationStamp
import org.springframework.stereotype.Component

/**
 * Associated of a [GQLTypeValidationStamp] together with the list
 * of associated [GQLTypeValidationRun] for a build.
 */
@Component
class GQLTypeValidation(
    private val validationStamp: GQLTypeValidationStamp,
    private val validationRun: GQLTypeValidationRun,
    private val validationRunStatusService: ValidationRunStatusService,
) : GQLType {

    companion object {
        const val VALIDATION = "Validation"
        const val VALIDATION_RUN_STATUS_COUNT = "ValidationRunStatusCount"
    }

    override val typeName: String get() = VALIDATION

    override fun createType(cache: GQLTypeCache): GraphQLObjectType = GraphQLObjectType.newObject()
        .name(VALIDATION)
        // Validation stamp
        .field {
            it.name("validationStamp")
                .description("Associated validation stamp")
                .type(validationStamp.typeRef)
        }
        // Validation runs
        .field {
            it.name("validationRuns")
                .description("Associated validation runs")
                .argument { a ->
                    a.name("count")
                        .description("Maximum number of validation runs")
                        .type(Scalars.GraphQLInt)
                        .defaultValue(50)
                }
                .type(listType(validationRun.typeRef))
                .dataFetcher { env ->
                    val data: GQLTypeValidationData = env.getSource()!!
                    val count: Int? = env.getArgument("count")
                    if (count != null) {
                        data.validationRuns.take(count)
                    } else {
                        data.validationRuns
                    }
                }
        }
        // Counts of runs per last status
        .field {
            it.name("runStatusCounts")
                .description(
                    "Number of validation runs of the build for this validation stamp, per last status of the runs. " +
                            "Statuses without any run are not listed. Computed once per build for all its validation stamps."
                )
                .type(listType(cache.getOrCreate(VALIDATION_RUN_STATUS_COUNT) { createCountType() }))
                .dataFetcher { env ->
                    val data: GQLTypeValidationData = env.getSource()!!
                    data.runStatusCounts.map { (statusId, count) ->
                        ValidationRunStatusCount(
                            statusID = validationRunStatusService.getValidationRunStatus(statusId),
                            count = count,
                        )
                    }
                }
        }
        // OK
        .build()

    private fun createCountType(): GraphQLObjectType = GraphQLObjectType.newObject()
        .name(VALIDATION_RUN_STATUS_COUNT)
        .description("Number of validation runs having a given last status")
        .field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(ValidationRunStatusCount::statusID.name)
                .description("Last status of the runs")
                .type(GraphQLNonNull(GraphQLTypeReference(GQLTypeValidationRunStatusID.VALIDATION_RUN_STATUS_ID)))
                .build()
        )
        .field(
            GraphQLFieldDefinition.newFieldDefinition()
                .name(ValidationRunStatusCount::count.name)
                .description("Number of runs")
                .type(GraphQLNonNull(Scalars.GraphQLInt))
                .build()
        )
        .build()

    data class ValidationRunStatusCount(
        val statusID: ValidationRunStatusID,
        val count: Int,
    )

    /**
     * @property runStatusCounts Counts of the runs per ID of their last status, empty when not computed
     */
    data class GQLTypeValidationData(
        val validationStamp: ValidationStamp,
        val validationRuns: List<ValidationRun>,
        val runStatusCounts: Map<String, Int> = emptyMap(),
    )

}
