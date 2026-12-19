package net.nemerosa.ontrack.model.dashboards

import net.nemerosa.ontrack.model.exceptions.InputException
import net.nemerosa.ontrack.model.exceptions.NotFoundException

class WidgetDefinitionNotFoundException(id: String) : NotFoundException(
    "Widget definition not found: $id"
)

class WidgetDefinitionNameAlreadyExistsException(name: String) : InputException(
    "Widget definition with the same name already exists: $name"
)

class WidgetDefinitionNameRequiredException : InputException(
    "A widget definition needs a name to be published."
)

/**
 * The content of a widget definition cannot be published.
 *
 * @property problems Every problem of the content
 */
class WidgetDefinitionInvalidException(
    val problems: List<WidgetDefinitionProblem>,
) : InputException(
    "The widget definition cannot be published, it has ${problems.size} problem(s): " +
            problems.joinToString(" ") { "[${it.location}] ${it.message}" }
)

class WidgetDefinitionNotDraftException(definition: WidgetDefinition) : InputException(
    "The widget definition ${definition.id} is not a draft."
)

class WidgetDefinitionNotPublishedException(definition: WidgetDefinition) : InputException(
    "The widget definition ${definition.id} is not published."
)

class WidgetDefinitionAlreadySharedException(definition: WidgetDefinition) : InputException(
    "The widget definition ${definition.id} is already shared."
)

class WidgetDefinitionDraftAlreadyOpenException(definition: WidgetDefinition) : InputException(
    "Another user is already editing the widget definition ${definition.id}."
)
