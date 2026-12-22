package net.nemerosa.ontrack.model.events

import net.nemerosa.ontrack.common.BaseException

class EventMissingRefEntityException(template: String) :
    BaseException("Event cannot be defined because reference entity is not defined in template: $template")
