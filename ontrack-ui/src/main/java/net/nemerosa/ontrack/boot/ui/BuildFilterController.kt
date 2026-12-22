package net.nemerosa.ontrack.boot.ui

import jakarta.validation.Valid
import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.buildfilter.BuildFilterInput
import net.nemerosa.ontrack.model.buildfilter.BuildFilterResource
import net.nemerosa.ontrack.model.buildfilter.BuildFilterService
import net.nemerosa.ontrack.model.structure.ID
import org.apache.commons.lang3.Strings
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

/**
 * Management of build filters for the branches.
 */
@RestController
@RequestMapping("/rest")
class BuildFilterController(
    private val buildFilterService: BuildFilterService,
) {

    /**
     * Returns the list of existing filters for this branch and the current user.
     *
     * @param branchId ID of the branch to get the filter for.
     */
    @RequestMapping(value = ["branches/{branchId}/filters"], method = [RequestMethod.GET])
    fun buildFilters(@PathVariable branchId: ID): List<BuildFilterResource<*>> =
        buildFilterService.getBuildFilters(branchId).toList()

    /**
     * Creating a filter
     */
    @RequestMapping(value = ["branches/{branchId}/filters"], method = [RequestMethod.POST])
    fun createFilter(@PathVariable branchId: ID, @RequestBody @Valid input: BuildFilterInput): ResponseEntity<Ack> =
        ResponseEntity.ok(
            buildFilterService.saveFilter(branchId, input.isShared, input.name!!, input.type!!, input.data!!)
        )

    /**
     * Saving a filter
     */
    @RequestMapping(value = ["branches/{branchId}/filters/{name}"], method = [RequestMethod.PUT])
    fun saveFilter(
        @PathVariable branchId: ID,
        @PathVariable name: String,
        @RequestBody @Valid input: BuildFilterInput,
    ): ResponseEntity<Ack> {
        if (!Strings.CS.equals(name, input.name)) {
            throw IllegalArgumentException("The input name must be identical to the one in the URI.")
        }
        return ResponseEntity.ok(
            buildFilterService.saveFilter(branchId, input.isShared, name, input.type!!, input.data!!)
        )
    }

    /**
     * Deletes a filter
     */
    @RequestMapping(value = ["branches/{branchId}/filters/{name}"], method = [RequestMethod.DELETE])
    fun deleteFilter(@PathVariable branchId: ID, @PathVariable name: String): ResponseEntity<Ack> =
        ResponseEntity.ok(
            buildFilterService.deleteFilter(branchId, name)
        )
}
