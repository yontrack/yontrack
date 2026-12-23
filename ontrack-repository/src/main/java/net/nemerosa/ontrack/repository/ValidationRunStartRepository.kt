package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.model.structure.ValidationRunStart

/**
 * Storage of the starts of validations (#2291).
 */
interface ValidationRunStartRepository {

    /**
     * Saves a start, replacing any previous one for the same build and validation stamp.
     */
    fun saveValidationRunStart(start: ValidationRunStart)

    /**
     * Starts of the validations of a build.
     */
    fun getValidationRunStarts(buildId: Int): List<ValidationRunStart>

    /**
     * Starts of the validations of the builds of a branch, from a given build on.
     */
    fun getBranchValidationRunStarts(branchId: Int, fromBuildId: Int): List<ValidationRunStart>

    /**
     * Deletes the start of a validation stamp of a build when it is not after [time].
     */
    fun deleteValidationRunStartNotAfter(buildId: Int, validationStampId: Int, time: java.time.LocalDateTime)
}
