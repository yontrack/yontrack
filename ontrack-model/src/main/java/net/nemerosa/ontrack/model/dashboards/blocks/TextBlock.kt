package net.nemerosa.ontrack.model.dashboards.blocks

import net.nemerosa.ontrack.json.asJson
import org.springframework.stereotype.Component

/**
 * Plain text, made of literals and bindings put end to end.
 */
@Component
class TextBlock : AbstractBlock(
    key = "Text",
    name = "Text",
    description = "Plain text: one literal or one binding, or a list of them put end to end without any " +
            "separator, as in [\"Last build: \", {\"\$path\": \"/build/name\"}]. Never HTML, never markdown, " +
            "and nothing in a literal is interpolated.",
    options = blockOptions {
        schema(
            "content",
            mapOf(
                "description" to "Text to show: one value, or a list of values put end to end",
                "anyOf" to listOf(
                    mapOf("\$ref" to ViewSchema.ref(ViewSchema.DEF_VALUE)),
                    mapOf(
                        "type" to "array",
                        "items" to mapOf("\$ref" to ViewSchema.ref(ViewSchema.DEF_VALUE)),
                    ),
                ),
            ).asJson(),
            required = true,
        )
        tone("tone", "Tone of the text - success, warning, error, info or neutral - shown by its colour and an icon")
    },
)
