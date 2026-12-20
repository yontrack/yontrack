package net.nemerosa.ontrack.model.dashboards

import net.nemerosa.ontrack.model.exceptions.InputException
import net.nemerosa.ontrack.model.exceptions.NotFoundException

class DashboardCannotSaveBuiltInException: InputException(
    """Cannot save built-in dashboards."""
)

class DashboardCannotDeleteBuiltInException: InputException(
    """Cannot delete built-in dashboards."""
)

class DashboardUuidNotFoundException(uuid: String) : NotFoundException(
    "Dashboard key not found: $uuid"
)

class DashboardWidgetUuidNotFoundException(dashboard: Dashboard, uuid: String) : NotFoundException(
    "Widget $uuid not found in dashboard with key ${dashboard.uuid}"
)

class DashboardNameAlreadyExistsException(name: String): InputException(
    "Dashboard with the same name already exists: $name"
)

class DashboardWidgetDefinitionRequiredException : InputException(
    "A configurable widget needs a widget definition."
)

/**
 * Says the same for a definition which does not exist, which is a draft, and which is private to
 * somebody else: what the user cannot see is not revealed.
 */
class DashboardWidgetDefinitionNotAvailableException(id: String) : InputException(
    "The widget definition $id does not exist, is not published or cannot be seen."
)

/**
 * A shared dashboard uses only shared widget definitions.
 *
 * @param names Names of the private definitions the dashboard uses - the current user sees them
 */
class DashboardPrivateWidgetDefinitionsException(names: List<String>) : InputException(
    "A shared dashboard uses only shared widget definitions. " +
            "These ones are private: ${names.sorted().joinToString(", ")}."
)

/**
 * Unsharing does not exist.
 */
class DashboardCannotUnshareException : InputException(
    "A shared dashboard cannot be made private again."
)

/**
 * In the YAML of a dashboard, a configurable widget refers to its definition by name: one the file
 * embeds, or one which is already there.
 *
 * Says the same for a definition which does not exist, which is a draft, and which is private to
 * somebody else: what the user cannot see is not revealed.
 */
class DashboardWidgetDefinitionNameNotFoundException(name: String) : InputException(
    "The widget definition \"$name\" is neither in the file nor an existing published definition which can be seen."
)

/**
 * In the YAML of a dashboard, the name of a widget definition identifies it.
 */
class DashboardWidgetDefinitionDuplicateException(name: String) : InputException(
    "The widget definition \"$name\" is declared several times for the same dashboard."
)

/**
 * A widget definition embedded in the YAML of a dashboard cannot be published, which refuses the
 * whole import.
 *
 * @property name Name of the definition
 * @property problems Every problem of its content
 */
class DashboardWidgetDefinitionInvalidException(
    val name: String,
    val problems: List<WidgetDefinitionProblem>,
) : InputException(
    "The widget definition \"$name\" cannot be imported, it has ${problems.size} problem(s): " +
            problems.joinToString(" ") { "[${it.location}] ${it.message}" }
)
