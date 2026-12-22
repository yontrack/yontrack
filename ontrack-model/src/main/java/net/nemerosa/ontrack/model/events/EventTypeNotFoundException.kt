package net.nemerosa.ontrack.model.events

import net.nemerosa.ontrack.common.BaseException

class EventTypeNotFoundException(id: String) : BaseException("Event type not found for $id")
