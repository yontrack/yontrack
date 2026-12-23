package net.nemerosa.ontrack.model.structure

import net.nemerosa.ontrack.common.api.APIDescription

/**
 * Start of a validation of a build, reported by its pipeline before its result (#2291).
 *
 * A validation run only exists once it reports; a start says that the pipeline is running it. There is
 * one start per build and validation stamp - the latest one - kept once the run reports.
 *
 * @property buildId ID of the build
 * @property validationStampId ID of the validation stamp
 * @property signature When the validation started, and who reported it
 * @property url Link to the pipeline run, if any
 */
@APIDescription("Start of a validation of a build, reported by its pipeline before its result")
data class ValidationRunStart(
    val buildId: Int,
    val validationStampId: Int,
    val signature: Signature,
    val url: String?,
)
