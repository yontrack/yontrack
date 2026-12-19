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
