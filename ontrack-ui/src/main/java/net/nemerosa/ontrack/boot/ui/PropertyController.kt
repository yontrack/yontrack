package net.nemerosa.ontrack.boot.ui

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.structure.*
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.*
import tools.jackson.databind.JsonNode

/**
 * UI end point for the management of properties.
 */
@RestController
@RequestMapping("/rest/properties")
class PropertyController(
    private val propertyService: PropertyService,
    structureService: StructureService,
) : AbstractProjectEntityController(structureService) {

    /**
     * Gets the list of properties for a given entity and for the current user.
     *
     * @param entityType Entity type
     * @param id         Entity ID
     * @return List of properties
     */
    @GetMapping("{entityType}/{id}")
    fun getProperties(@PathVariable entityType: ProjectEntityType, @PathVariable id: ID): List<Property<*>> {
        val entity = getEntity(entityType, id)
        return propertyService.getProperties(entity)
    }

    /**
     * Gets the value for a given property for an entity. If the property is not set, a non-null
     * [net.nemerosa.ontrack.model.structure.Property] is returned but is marked as
     * [empty][net.nemerosa.ontrack.model.structure.Property.isEmpty].
     * If the property is not opened for viewing, the call could be rejected with an
     * authorization exception.
     *
     * @param entityType       Type of the entity to get the edition form for
     * @param id               ID of the entity to get the edition form for
     * @param propertyTypeName Fully qualified name of the property to get the form for
     * @return A response that defines the property
     */
    @RequestMapping(value = ["{entityType}/{id}/{propertyTypeName}/view"], method = [RequestMethod.GET])
    fun getPropertyValue(
        @PathVariable entityType: ProjectEntityType,
        @PathVariable id: ID,
        @PathVariable propertyTypeName: String,
    ): Property<*> =
        propertyService.getProperty<Any>(getEntity(entityType, id), propertyTypeName)

    /**
     * Edits the value of a property.
     *
     * @param entityType       Type of the entity to edit
     * @param id               ID of the entity to edit
     * @param propertyTypeName Fully qualified name of the property to edit
     * @param data             Raw JSON data for the property value
     */
    @RequestMapping(value = ["{entityType}/{id}/{propertyTypeName}/edit"], method = [RequestMethod.PUT])
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun editProperty(
        @PathVariable entityType: ProjectEntityType,
        @PathVariable id: ID,
        @PathVariable propertyTypeName: String,
        @RequestBody data: JsonNode,
    ): Ack =
        propertyService.editProperty(
            getEntity(entityType, id),
            propertyTypeName,
            data
        )

    /**
     * Deletes the value of a property.
     *
     * @param entityType       Type of the entity to edit
     * @param id               ID of the entity to edit
     * @param propertyTypeName Fully qualified name of the property to delete
     */
    @RequestMapping(value = ["{entityType}/{id}/{propertyTypeName}/edit"], method = [RequestMethod.DELETE])
    @ResponseStatus(HttpStatus.ACCEPTED)
    fun deleteProperty(
        @PathVariable entityType: ProjectEntityType,
        @PathVariable id: ID,
        @PathVariable propertyTypeName: String,
    ): Ack =
        propertyService.deleteProperty(
            getEntity(entityType, id),
            propertyTypeName
        )

}
