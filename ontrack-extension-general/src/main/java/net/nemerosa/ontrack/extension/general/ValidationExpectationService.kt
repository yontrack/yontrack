package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build

/**
 * Validations which the builds of a branch are expected to get, and which have not reported (#2283):
 * running, waiting or stuck. Computed when asked for, never stored.
 */
interface ValidationExpectationService {

    /**
     * Expected validations of the tracked builds of a branch, in three queries for the whole branch.
     */
    fun getBranchExpectations(branch: Branch): BranchValidationExpectations
}

/**
 * Expected validations of the tracked builds of a branch.
 *
 * @property byBuild Expected validations per build ID - builds without any are not indexed
 */
data class BranchValidationExpectations(
    val byBuild: Map<Int, List<ValidationExpectation>>,
) {
    /**
     * Expected validations of a build, empty when it has none.
     */
    fun forBuild(build: Build): List<ValidationExpectation> = byBuild[build.id()] ?: emptyList()

    /**
     * State of the validation of a stamp for a build, as the promotions read it: `null` when it is not
     * expected, or when it is a re-run (#2291) - the promotions follow the last run.
     */
    fun stateOf(build: Build, validationStampId: Int): ValidationExpectationState? =
        forBuild(build).firstOrNull { it.validationStampId == validationStampId && !it.rerun }?.state
}
