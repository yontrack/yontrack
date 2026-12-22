package net.nemerosa.ontrack.boot.ui

import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.StructureService

abstract class AbstractProjectEntityController(
    protected val structureService: StructureService,
) {

    protected fun getEntity(entityType: ProjectEntityType, id: ID): ProjectEntity =
        entityType.getEntityFn(structureService).apply(id)
}
