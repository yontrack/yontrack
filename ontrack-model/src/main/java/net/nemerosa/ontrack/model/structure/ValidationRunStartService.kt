package net.nemerosa.ontrack.model.structure

import java.time.LocalDateTime

/**
 * Starts of validations, reported by the pipelines (#2291).
 */
interface ValidationRunStartService {

    /**
     * Reports a validation of a build as started, replacing any previous start of it.
     *
     * The validation stamp is resolved, or created, as for a new validation run, and the same
     * authorization is needed.
     *
     * @param build Build being validated
     * @param validationStampName Name of the validation stamp
     * @param url Link to the pipeline run, if any
     * @param dateTime When the validation started - now by default
     * @return The start
     */
    fun startValidationRun(
        build: Build,
        validationStampName: String,
        url: String? = null,
        dateTime: LocalDateTime? = null,
    ): ValidationRunStart

    /**
     * Starts of the validations of a build.
     */
    fun getValidationRunStarts(build: Build): List<ValidationRunStart>

    /**
     * Starts of the validations of the builds of a branch, from a given build on, in one query.
     *
     * @param branch Branch
     * @param fromBuildId ID of the oldest build to read
     */
    fun getBranchValidationRunStarts(branch: Branch, fromBuildId: Int): List<ValidationRunStart>
}
