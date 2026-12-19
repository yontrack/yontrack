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

/**
 * A widget definition in use is not deleted.
 *
 * The message gives the number of dashboards and never their names: most of them may be the
 * private dashboards of other users.
 *
 * @property count Number of dashboards using the definition, whoever they belong to
 */
class WidgetDefinitionInUseException(
    definition: WidgetDefinition,
    val count: Int,
) : InputException(
    "The widget definition \"${definition.name}\" cannot be deleted: it is used by " +
            (if (count == 1) "1 dashboard" else "$count dashboards") + "."
)
