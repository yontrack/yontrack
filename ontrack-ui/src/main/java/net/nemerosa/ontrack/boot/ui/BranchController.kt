package net.nemerosa.ontrack.boot.ui

import jakarta.validation.Valid
import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.structure.*
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/rest/structure")
class BranchController(
    private val structureService: StructureService,
    private val copyService: CopyService,
    private val branchFavouriteService: BranchFavouriteService,
) {

    @RequestMapping(value = ["projects/{projectId}/branches"], method = [RequestMethod.GET])
    fun getBranchListForProject(@PathVariable projectId: ID): List<Branch> =
        structureService.getBranchesForProject(projectId)

    @RequestMapping(value = ["projects/{projectId}/branches/create"], method = [RequestMethod.POST])
    fun newBranch(
        @PathVariable projectId: ID,
        @RequestBody @Valid nameDescription: NameDescriptionState,
    ): ResponseEntity<Branch> {
        // Gets the project
        val project = structureService.getProject(projectId)
        // Creates a new branch instance
        var branch = Branch.of(project, nameDescription)
        // Saves it into the repository
        branch = structureService.newBranch(branch)
        // OK
        return ResponseEntity.ok(branch)
    }

    @RequestMapping(value = ["branches/{branchId}"], method = [RequestMethod.GET])
    fun getBranch(@PathVariable branchId: ID): ResponseEntity<Branch> =
        ResponseEntity.ok(structureService.getBranch(branchId))

    @RequestMapping(value = ["branches/{branchId}"], method = [RequestMethod.DELETE])
    fun deleteBranch(@PathVariable branchId: ID): ResponseEntity<Ack> =
        ResponseEntity.ok(structureService.deleteBranch(branchId))

    @RequestMapping(value = ["branches/{branchId}/update"], method = [RequestMethod.PUT])
    fun updateBranch(
        @PathVariable branchId: ID,
        @RequestBody @Valid form: NameDescriptionState,
    ): ResponseEntity<Branch> {
        // Loads and updates branch
        val branch = structureService.getBranch(branchId).update(form)
        // Saves the branch
        structureService.saveBranch(branch)
        // OK
        return ResponseEntity.ok(branch)
    }

    @RequestMapping(value = ["branches/{branchId}/enable"], method = [RequestMethod.PUT])
    fun enableBranch(@PathVariable branchId: ID): ResponseEntity<Branch> {
        // Loads and updates branch
        val branch = structureService.getBranch(branchId)
        // Saves the branch
        return ResponseEntity.ok(structureService.enableBranch(branch))
    }

    @RequestMapping(value = ["branches/{branchId}/disable"], method = [RequestMethod.PUT])
    fun disableBranch(@PathVariable branchId: ID): ResponseEntity<Branch> {
        // Loads and updates branch
        val branch = structureService.getBranch(branchId).withDisabled(true)
        // Disables the branch
        return ResponseEntity.ok(structureService.disableBranch(branch))
    }

    /**
     * Copies the configuration from a branch into this one.
     */
    @RequestMapping(value = ["branches/{branchId}/copy"], method = [RequestMethod.PUT])
    fun copy(@PathVariable branchId: ID, @RequestBody request: BranchCopyRequest): ResponseEntity<Branch> {
        // Gets the branch
        val branch = structureService.getBranch(branchId)
        // Performs the copy
        return ResponseEntity.ok(copyService.copy(branch, request))
    }

    /**
     * Bulk update for a branch.
     */
    @RequestMapping(value = ["branches/{branchId}/update/bulk"], method = [RequestMethod.PUT])
    fun bulkUpdate(@PathVariable branchId: ID, @RequestBody request: BranchBulkUpdateRequest): ResponseEntity<Branch> {
        // Gets the branch
        val branch = structureService.getBranch(branchId)
        // Performs the update
        return ResponseEntity.ok(copyService.update(branch, request))
    }

    /**
     * Clones this branch into another one.
     */
    @RequestMapping(value = ["branches/{branchId}/clone"], method = [RequestMethod.POST])
    fun clone(@PathVariable branchId: ID, @RequestBody request: BranchCloneRequest): ResponseEntity<Branch> {
        // Gets the branch
        val branch = structureService.getBranch(branchId)
        // Performs the clone
        return ResponseEntity.ok(copyService.cloneBranch(branch, request))
    }

    @RequestMapping(value = ["branches/{branchId}/favourite"], method = [RequestMethod.PUT])
    fun favouriteBranch(@PathVariable branchId: ID): ResponseEntity<Branch> {
        val branch = structureService.getBranch(branchId)
        branchFavouriteService.setBranchFavourite(branch, true)
        return ResponseEntity.ok(branch)
    }

    @RequestMapping(value = ["branches/{branchId}/unfavourite"], method = [RequestMethod.PUT])
    fun unfavouriteBranch(@PathVariable branchId: ID): ResponseEntity<Branch> {
        val branch = structureService.getBranch(branchId)
        branchFavouriteService.setBranchFavourite(branch, false)
        return ResponseEntity.ok(branch)
    }

}
