package net.nemerosa.ontrack.model.structure

/**
 * The last build of a branch, before a given build, matching a filter.
 *
 * @property build The matching build, `null` when none matches, or when the filter cannot apply
 * @property distance Number of builds from the matching build to the given one: 1 for the previous
 * build, `null` when there is no matching build
 * @property error Why the filter cannot apply on the branch, `null` when it can
 */
data class BuildBefore(
    val build: Build?,
    val distance: Int?,
    val error: String?,
) {
    companion object {
        fun none() = BuildBefore(build = null, distance = null, error = null)
        fun error(message: String) = BuildBefore(build = null, distance = null, error = message)
    }
}
