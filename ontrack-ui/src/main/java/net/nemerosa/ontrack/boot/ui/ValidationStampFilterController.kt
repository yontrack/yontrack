package net.nemerosa.ontrack.boot.ui

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.exceptions.ValidationStampFilterNotShareableException
import net.nemerosa.ontrack.model.structure.*
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/rest/validation-stamp-filters")
class ValidationStampFilterController(
    private val structureService: StructureService,
    private val filterService: ValidationStampFilterService,
) {

    @GetMapping("/branch/{branchId}/all")
    fun getAllBranchValidationStampFilters(@PathVariable branchId: ID): List<ValidationStampFilter> =
        filterService.getBranchValidationStampFilters(
            structureService.getBranch(branchId),
            true
        )

    @PostMapping("/branch/{branchId}/create")
    fun createBranchValidationStampFilterForm(
        @PathVariable branchId: ID,
        @RequestBody input: NameDescription,
    ): ResponseEntity<ValidationStampFilter> {
        // Gets all validation stamp names
        val vsNames = structureService.getValidationStampListForBranch(branchId).map { it.name }
        return ResponseEntity.ok(
            filterService.newValidationStampFilter(
                ValidationStampFilter(
                    ID.NONE,
                    input.name,
                    vsNames,
                    null,
                    structureService.getBranch(branchId)
                )
            )
        )
    }

    @PutMapping("/{validationStampFilterId}/update")
    fun updateValidationStampFilter(
        @PathVariable validationStampFilterId: ID,
        @RequestBody input: ValidationStampFilterInput,
    ): ResponseEntity<ValidationStampFilter> {
        // Changes the validation stamp filter
        val filter = filterService.getValidationStampFilter(validationStampFilterId)
            .withName(input.name)
            .withVsNames(input.vsNames)
        // Saves it
        filterService.saveValidationStampFilter(filter)
        // OK
        return ResponseEntity.ok(filter)
    }

    @DeleteMapping("/{validationStampFilterId}/delete")
    fun deleteValidationStampFilter(@PathVariable validationStampFilterId: ID): ResponseEntity<Ack> =
        ResponseEntity.ok(
            filterService.deleteValidationStampFilter(
                filterService.getValidationStampFilter(validationStampFilterId)
            )
        )

    @PutMapping("/{validationStampFilterId}/share/project")
    fun shareValidationStampFilterAtProject(@PathVariable validationStampFilterId: ID): ResponseEntity<ValidationStampFilter> {
        val filter = filterService.getValidationStampFilter(validationStampFilterId)
        val branch = filter.branch
            ?: throw ValidationStampFilterNotShareableException(filter.name, "no branch is associated with the filter")
        return ResponseEntity.ok(
            filterService.shareValidationStampFilter(
                filter,
                branch.project
            )
        )
    }

    @PutMapping("/{validationStampFilterId}/share/global")
    fun shareValidationStampFilterAtGlobal(@PathVariable validationStampFilterId: ID): ResponseEntity<ValidationStampFilter> {
        val filter = filterService.getValidationStampFilter(validationStampFilterId)
        return ResponseEntity.ok(
            filterService.shareValidationStampFilter(
                filter
            )
        )
    }

}
