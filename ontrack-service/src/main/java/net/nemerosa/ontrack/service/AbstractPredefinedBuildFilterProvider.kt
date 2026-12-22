package net.nemerosa.ontrack.service

import tools.jackson.databind.JsonNode
import java.util.*

abstract class AbstractPredefinedBuildFilterProvider : AbstractBuildFilterProvider<Any>() {

    override val isPredefined: Boolean = true

    /**
     * A predefined filter has no data: any non-null object does. This is the object the Java
     * version returned.
     */
    override fun parse(data: JsonNode): Any = Optional.of(Any())

}
