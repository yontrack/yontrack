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
