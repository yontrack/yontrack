package net.nemerosa.ontrack.demo.seed

import net.nemerosa.ontrack.json.parseAsJson
import tools.jackson.databind.JsonNode

/**
 * The query and the view of the widget definitions of the dataset, kept in the `demo/widgets`
 * resources of this module: `<definition>.graphql` and `<definition>.view.json`.
 *
 * Resources rather than Kotlin strings: a GraphQL query and a view are full of `$`, which Kotlin
 * would have escaped one by one, and the files read as what a user writes in the widget designer -
 * they are worked examples, to copy as they are.
 */
internal object WidgetDefinitionFiles {

    private const val ROOT = "/demo/widgets/"

    /** The GraphQL query of [definition]. */
    fun query(definition: String): String = text("$definition.graphql")

    /** The view of [definition]. */
    fun view(definition: String): JsonNode = text("$definition.view.json").parseAsJson()

    private fun text(resource: String): String =
        WidgetDefinitionFiles::class.java.getResourceAsStream(ROOT + resource)
            ?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error("No widget definition file $resource in the resources of the demo seed")
}
