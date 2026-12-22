package net.nemerosa.ontrack.model.events

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.model.structure.ProjectEntityType

class EventMissingEntityException(template: String, projectEntityType: ProjectEntityType) :
    BaseException("Event cannot be defined because entity $projectEntityType is not defined in template: $template")
