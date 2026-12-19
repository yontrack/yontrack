package net.nemerosa.ontrack.model.dashboards

/**
 * Type of a [variable][WidgetDefinitionVariable] of a widget definition.
 *
 * @property entity `true` for a Yontrack entity, whose value is stored by name
 */
enum class WidgetDefinitionVariableType(
    val entity: Boolean = false,
) {
    STRING,
    NUMBER,
    BOOLEAN,

    /**
     * One value among the choices of the variable
     */
    CHOICE,

    /**
     * A project: its name
     */
    PROJECT(entity = true),

    /**
     * A branch: its project and its name
     */
    BRANCH(entity = true),

    /**
     * A promotion level: its project, its branch and its name
     */
    PROMOTION_LEVEL(entity = true),

    /**
     * A validation stamp: its project, its branch and its name
     */
    VALIDATION_STAMP(entity = true),
}
