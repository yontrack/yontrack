package net.nemerosa.ontrack.boot.ui

import jakarta.validation.Valid
import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.annotations.API
import net.nemerosa.ontrack.model.annotations.APIMethod
import net.nemerosa.ontrack.model.structure.*
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/rest/structure/projects")
@API("Management of projects")
class ProjectController(
    private val structureService: StructureService,
    private val copyService: CopyService,
    private val projectFavouriteService: ProjectFavouriteService,
) {

    @RequestMapping(value = [""], method = [RequestMethod.GET])
    fun getProjectList(): List<Project> = structureService.projectList

    @RequestMapping(value = ["create"], method = [RequestMethod.POST])
    @ResponseStatus(HttpStatus.CREATED)
    fun newProject(@RequestBody @Valid nameDescription: NameDescriptionState): ResponseEntity<Project> {
        // Creates a new project instance
        var project = Project.of(nameDescription)
        // Saves it into the repository
        project = structureService.newProject(project)
        // OK
        return ResponseEntity.ok(project)
    }

    @RequestMapping(value = ["{projectId}"], method = [RequestMethod.GET])
    fun getProject(@PathVariable projectId: ID): ResponseEntity<Project> =
        ResponseEntity.ok(structureService.getProject(projectId))

    @RequestMapping(value = ["{projectId}"], method = [RequestMethod.DELETE])
    fun deleteProject(@PathVariable projectId: ID): ResponseEntity<Ack> =
        ResponseEntity.ok(structureService.deleteProject(projectId))

    @RequestMapping(value = ["{projectId}/update"], method = [RequestMethod.PUT])
    @APIMethod(value = "Updates project")
    fun saveProject(
        @PathVariable projectId: ID,
        @RequestBody @Valid nameDescription: NameDescriptionState,
    ): ResponseEntity<Project> {
        // Gets from the repository
        var project = structureService.getProject(projectId)
        // Updates
        project = project.update(nameDescription)
        // Saves in repository
        structureService.saveProject(project)
        // As resource
        return ResponseEntity.ok(project)
    }

    @RequestMapping(value = ["{projectId}/enable"], method = [RequestMethod.PUT])
    fun enableProject(@PathVariable projectId: ID): ResponseEntity<Project> {
        // Gets from the repository
        val project = structureService.getProject(projectId)
        // Saves in repository
        return ResponseEntity.ok(structureService.enableProject(project))
    }

    @RequestMapping(value = ["{projectId}/disable"], method = [RequestMethod.PUT])
    fun disableProject(@PathVariable projectId: ID): ResponseEntity<Project> {
        // Gets from the repository
        val project = structureService.getProject(projectId)
        // Saves in repository
        return ResponseEntity.ok(structureService.disableProject(project))
    }

    /**
     * Clones this project into another one.
     */
    @RequestMapping(value = ["{projectId}/clone"], method = [RequestMethod.POST])
    fun clone(@PathVariable projectId: ID, @RequestBody request: ProjectCloneRequest): ResponseEntity<Project> {
        // Gets the project
        val project = structureService.getProject(projectId)
        // Performs the clone
        return ResponseEntity.ok(copyService.cloneProject(project, request))
    }

    @RequestMapping(value = ["{projectId}/favourite"], method = [RequestMethod.PUT])
    fun favouriteProject(@PathVariable projectId: ID): ResponseEntity<Project> {
        val project = structureService.getProject(projectId)
        projectFavouriteService.setProjectFavourite(project, true)
        return ResponseEntity.ok(project)
    }

    @RequestMapping(value = ["{projectId}/unfavourite"], method = [RequestMethod.PUT])
    fun unfavouriteProject(@PathVariable projectId: ID): ResponseEntity<Project> {
        val project = structureService.getProject(projectId)
        projectFavouriteService.setProjectFavourite(project, false)
        return ResponseEntity.ok(project)
    }

}
