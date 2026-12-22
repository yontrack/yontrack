package net.nemerosa.ontrack.model.events

import net.nemerosa.ontrack.common.BaseException

class EventMissingValueException(template: String, valueKey: String) :
    BaseException("Event cannot be defined because value with key $valueKey is not defined in template: $template")
