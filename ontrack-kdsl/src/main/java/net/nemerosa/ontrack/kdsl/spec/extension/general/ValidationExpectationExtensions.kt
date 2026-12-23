package net.nemerosa.ontrack.kdsl.spec.extension.general

import net.nemerosa.ontrack.kdsl.connector.graphql.GraphQLMissingDataException
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.BuildValidationExpectationsQuery
import net.nemerosa.ontrack.kdsl.connector.graphqlConnector
import net.nemerosa.ontrack.kdsl.spec.Build
import java.time.LocalDateTime

/**
 * Validation which a build is expected to get and which has not reported (#2283, #2291).
 *
 * @property validationStampId ID of the validation stamp
 * @property state `RUNNING`, `WAITING`, `STUCK`, `SCHEDULED` or `SUPERSEDED`
 * @property startedAt When the pipeline reported the validation as started, if it did
 * @property startUrl Link to the pipeline run, given with the start
 * @property rerun A start after the last run of the stamp on the build
 */
data class ValidationExpectation(
    val validationStampId: Int,
    val state: String,
    val startedAt: LocalDateTime?,
    val startUrl: String?,
    val rerun: Boolean,
)

/**
 * Validations which this build is expected to get and which have not reported.
 */
val Build.validationExpectations: List<ValidationExpectation>
    get() = graphqlConnector.query(
        BuildValidationExpectationsQuery(buildId = id.toInt())
    )?.build?.validationExpectations?.map {
        ValidationExpectation(
            validationStampId = it.validationStampId,
            state = it.state.rawValue,
            startedAt = it.startedAt,
            startUrl = it.startUrl,
            rerun = it.rerun ?: false,
        )
    } ?: throw GraphQLMissingDataException("Did not get back the validation expectations of the build")
