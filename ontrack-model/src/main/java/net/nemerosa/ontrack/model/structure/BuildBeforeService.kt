package net.nemerosa.ontrack.model.structure

/**
 * Finding a reference build for a change log: the last build before a given one, on its branch,
 * which matches a filter.
 */
interface BuildBeforeService {

    /**
     * The last build before [build], on its branch and in build order, which matches the criteria
     * of [filter]. The `count` of the filter is ignored. A `since*` criterion, whose result moves
     * with the head of the branch, makes the filter not applicable, as does an invalid filter.
     */
    fun lastBuildBefore(build: Build, filter: StandardBuildFilterData): BuildBefore

    companion object {
        const val SINCE_NOT_USABLE = "Uses \"since\" criteria, which do not depend on the selected build."
    }
}
