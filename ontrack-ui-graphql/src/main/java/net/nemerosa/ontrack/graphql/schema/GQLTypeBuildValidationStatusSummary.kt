package net.nemerosa.ontrack.graphql.schema

import graphql.Scalars.GraphQLInt
import graphql.schema.GraphQLFieldDefinition.newFieldDefinition
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLTypeReference
import net.nemerosa.ontrack.graphql.support.listType
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import org.springframework.stereotype.Component

/**
 * Summary of the validation statuses of a build (#2307), used by the status quick filters of the build page.
 */
@Component
class GQLTypeBuildValidationStatusSummary : GQLType {

    companion object {
        const val BUILD_VALIDATION_STATUS_SUMMARY = "BuildValidationStatusSummary"
        const val BUILD_VALIDATION_STATUS_COUNT = "BuildValidationStatusCount"
    }

    override val typeName: String = BUILD_VALIDATION_STATUS_SUMMARY

    override fun createType(cache: GQLTypeCache): GraphQLObjectType = GraphQLObjectType.newObject()
        .name(BUILD_VALIDATION_STATUS_SUMMARY)
        .description(
            "Summary of the validations of a build: the number of its validation runs per last status, " +
                    "and the number of validation stamps of the branch without any run for this build."
        )
        .field(
            newFieldDefinition()
                .name(BuildValidationStatusSummary::statuses.name)
                .description(
                    "Number of validation runs of the build per last status of the runs. Only statuses " +
                            "with at least one run are listed. A count is the total size of " +
                            "`validationRunsPaginated` filtered on the same status."
                )
                .type(listType(cache.getOrCreate(BUILD_VALIDATION_STATUS_COUNT) { createCountType() }))
                .build()
        )
        .field(
            newFieldDefinition()
                .name(BuildValidationStatusSummary::notRunCount.name)
                .description("Number of validation stamps of the branch without any run for this build")
                .type(GraphQLNonNull(GraphQLInt))
                .build()
        )
        .build()

    private fun createCountType(): GraphQLObjectType = GraphQLObjectType.newObject()
        .name(BUILD_VALIDATION_STATUS_COUNT)
        .description("Number of validation runs of a build having a given last status")
        .field(
            newFieldDefinition()
                .name(BuildValidationStatusCount::statusID.name)
                .description("Last status of the runs")
                .type(GraphQLNonNull(GraphQLTypeReference(GQLTypeValidationRunStatusID.VALIDATION_RUN_STATUS_ID)))
                .build()
        )
        .field(
            newFieldDefinition()
                .name(BuildValidationStatusCount::count.name)
                .description("Number of validation runs of the build whose last status is this one")
                .type(GraphQLNonNull(GraphQLInt))
                .build()
        )
        .build()

    /**
     * @property statuses Counts of runs per last status, only for statuses having at least one run
     * @property notRunCount Number of validation stamps of the branch without any run for the build
     */
    data class BuildValidationStatusSummary(
        val statuses: List<BuildValidationStatusCount>,
        val notRunCount: Int,
    )

    data class BuildValidationStatusCount(
        val statusID: ValidationRunStatusID,
        val count: Int,
    )
}
