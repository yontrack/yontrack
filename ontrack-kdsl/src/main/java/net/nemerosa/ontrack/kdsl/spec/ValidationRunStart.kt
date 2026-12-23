package net.nemerosa.ontrack.kdsl.spec

import java.time.LocalDateTime

/**
 * Start of a validation of a build, reported by its pipeline before its result (#2291).
 *
 * @property validationStamp Name of the validation stamp
 * @property startedAt When the validation started
 * @property url Link to the pipeline run, if any
 */
data class ValidationRunStart(
    val validationStamp: String,
    val startedAt: LocalDateTime,
    val url: String?,
)
