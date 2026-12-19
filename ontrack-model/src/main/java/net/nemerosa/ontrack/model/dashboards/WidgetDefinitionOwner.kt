package net.nemerosa.ontrack.model.dashboards

/**
 * Who owns a [widget definition][WidgetDefinition], as it is shown to whoever sees the definition:
 * nothing of the account but what names it.
 *
 * @property id ID of the account
 * @property fullName Full name of a person, display name of an agent
 */
data class WidgetDefinitionOwner(
    val id: Int,
    val fullName: String,
)
