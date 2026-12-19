package net.nemerosa.ontrack.model.dashboards.blocks

import net.nemerosa.ontrack.json.asJson
import org.springframework.stereotype.Component

/**
 * A link to the page of an entity read in the result of the query.
 */
@Component
class EntityLinkBlock : AbstractBlock(
    key = "EntityLink",
    name = "Entity link",
    description = "A link to the page of a project, a branch, a build, a promotion level or a validation stamp. " +
            "The entity is an object of the result of the query, which must select its id - without it, " +
            "nothing is shown - and its name, shown as the text of the link. A branch or a build also shows " +
            "its displayName when selected, and a promotion level or a validation stamp its image when its " +
            "image field is selected.",
    options = blockOptions {
        choice("kind", "Kind of the entity", KINDS, required = true)
        schema(
            "entity",
            mapOf(
                "description" to "The entity, as an object of the result of the query with at least its id and its name: always a binding, never a literal",
                "\$ref" to ViewSchema.ref(ViewSchema.DEF_BINDING),
            ).asJson(),
            required = true,
        )
        text("text", "Text of the link, in place of the name of the entity")
    },
) {
    companion object {
        /**
         * The kinds of entity a link can lead to.
         */
        val KINDS = listOf("PROJECT", "BRANCH", "BUILD", "PROMOTION_LEVEL", "VALIDATION_STAMP")
    }
}
