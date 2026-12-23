package net.nemerosa.ontrack.extension.general

/**
 * Reads the history of a branch the expected validations are computed from (#2283).
 */
interface ValidationExpectationRepository {

    /**
     * Latest builds of a branch, newest first.
     *
     * @param branchId ID of the branch
     * @param count Maximum number of builds
     */
    fun getLatestBuilds(branchId: Int, count: Int): List<ValidationHistoryBuild>

    /**
     * Times of the runs of the builds of a branch, from a given build on, in one query for all the
     * validation stamps.
     *
     * @param branchId ID of the branch
     * @param fromBuildId ID of the oldest build to read
     * @return Times of the runs per validation stamp ID, then per build ID
     */
    fun getRunTimes(branchId: Int, fromBuildId: Int): Map<Int, Map<Int, ValidationRunTimes>>

    /**
     * For the starts of the validations of the builds of a branch (#2291), from a given build on, the creation
     * of the first run of the stamp on the build after the start - in one query for all the stamps.
     *
     * @return Creation of the first run after the start, per validation stamp ID, then per build ID - starts
     * without any run after them are not indexed
     */
    fun getRunTimesAfterStarts(branchId: Int, fromBuildId: Int): Map<Int, Map<Int, java.time.LocalDateTime>>
}
