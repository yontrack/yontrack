package net.nemerosa.ontrack.boot.ui

import net.nemerosa.ontrack.extension.api.EntityInformationExtension
import net.nemerosa.ontrack.extension.api.ExtensionManager
import net.nemerosa.ontrack.extension.api.model.EntityInformation
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.StructureService
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RestController

/**
 * Controller used to get extensions on project entities.
 */
@RestController
@RequestMapping("/rest/extensions/entity")
class ProjectEntityExtensionController(
    structureService: StructureService,
    private val extensionManager: ExtensionManager,
) : AbstractProjectEntityController(structureService) {

    /**
     * Gets the list of information extensions for an entity
     */
    @RequestMapping(value = ["information/{entityType}/{id}"], method = [RequestMethod.GET])
    fun getInformation(@PathVariable entityType: ProjectEntityType, @PathVariable id: ID): List<EntityInformation> {
        // Gets the entity
        val entity = getEntity(entityType, id)
        // List of informations to return
        return extensionManager.getExtensions(EntityInformationExtension::class.java)
            .mapNotNull { it.getInformation(entity) }
    }

}
