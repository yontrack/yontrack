package net.nemerosa.ontrack.extension.general.graphql

import graphql.Scalars.GraphQLInt
import graphql.schema.GraphQLObjectType
import net.nemerosa.ontrack.extension.general.ValidationExpectation
import net.nemerosa.ontrack.extension.general.ValidationExpectations.HISTORY_SIZE
import net.nemerosa.ontrack.extension.general.ValidationExpectations.LIMIT_MIN_BUILDS
import net.nemerosa.ontrack.graphql.support.GQLScalarLocalDateTime
import net.nemerosa.ontrack.graphql.schema.GQLType
import net.nemerosa.ontrack.graphql.schema.GQLTypeCache
import net.nemerosa.ontrack.graphql.support.*
import org.springframework.stereotype.Component

@Component
class GQLTypeValidationExpectation : GQLType {

    override fun getTypeName(): String = ValidationExpectation::class.java.simpleName

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLObjectType.newObject()
            .name(typeName)
            .description("Validation which a build is expected to get and which has not reported (in flight or stuck)")
            .field {
                it.name(ValidationExpectation::validationStampId.name)
                    .description("ID of the validation stamp")
                    .type(GraphQLInt.toNotNull())
            }
            .enumField(ValidationExpectation::state, "In flight or stuck")
            .stringListField(
                ValidationExpectation::requiredBy,
                "Names of the auto-promoted levels requiring the validation stamp - empty when only the history expects it",
            )
            .intField(
                ValidationExpectation::historyRuns,
                "Number of the preceding builds (at most $HISTORY_SIZE) having a run of the validation stamp",
            )
            .intField(ValidationExpectation::historyBuilds, "Number of the preceding builds looked at (at most $HISTORY_SIZE)")
            .longField(ValidationExpectation::elapsedMinutes, "Minutes since the creation of the build")
            .longField(
                ValidationExpectation::limitMinutes,
                "Limit after which the validation is stuck, in minutes, learned from the history of the stamp - " +
                        "null when fewer than $LIMIT_MIN_BUILDS builds have a run of it",
            )
            .intField(ValidationExpectation::limitBuilds, "Number of builds the limit is learned from")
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
            .build()
}
