package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.model.structure.ProjectEntityType

class PropertyUnsupportedEntityTypeException(typeName: String, entityType: ProjectEntityType) :
    BaseException("Entity type $entityType is not supported by property $typeName")
