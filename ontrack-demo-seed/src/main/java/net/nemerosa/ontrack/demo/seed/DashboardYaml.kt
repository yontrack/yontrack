package net.nemerosa.ontrack.demo.seed

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.yaml.Yaml

/**
 * The dashboard in the YAML form `applyDashboards` takes, its widget definitions embedded.
 *
 * This form is how a dashboard and its definitions are saved in one call, and what gives the
 * definitions a fixed identity: the instance finds an embedded definition by its name and updates
 * it, or creates it under an ID derived from that name - the same on every reset. A configurable
 * widget names its definition, as it does in the dataset, and the instance stores the ID.
 */
fun DemoDashboard.asYaml(): String {
    val definition = mapOf(
        "uuid" to uuid,
        "name" to name,
        "widgetDefinitions" to widgetDefinitions.map { definition ->
            mapOf(
                "name" to definition.name,
                "description" to definition.description,
                "query" to definition.query,
                "variables" to definition.variables.map { variable ->
                    listOfNotNull(
                        "name" to variable.name,
                        "label" to variable.label,
                        "type" to variable.type.name,
                        "required" to variable.required,
                        variable.default?.let { "default" to it },
                        variable.targets?.let { targets ->
                            "targets" to listOfNotNull(
                                targets.project?.let { "project" to it },
                                targets.branch?.let { "branch" to it },
                                targets.name?.let { "name" to it },
                            ).toMap()
                        },
                    ).toMap()
                },
                "view" to definition.view,
            )
        },
        "widgets" to widgets.map { widget ->
            mapOf(
                "uuid" to widget.uuid,
                "key" to widget.key,
                "layout" to mapOf(
                    "x" to widget.layout.x,
                    "y" to widget.layout.y,
                    "w" to widget.layout.w,
                    "h" to widget.layout.h,
                ),
                "config" to widget.config,
            )
        },
    )
    return Yaml().write(listOf(listOf(definition).asJson()))
}
