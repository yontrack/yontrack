package net.nemerosa.ontrack.model.events

import net.nemerosa.ontrack.common.BaseException
import net.nemerosa.ontrack.model.structure.ProjectEntity

class EventCannotRenderEntityException(template: String, projectEntity: ProjectEntity) :
    BaseException("Cannot render entity ${projectEntity.projectEntityType} for event: $template")
