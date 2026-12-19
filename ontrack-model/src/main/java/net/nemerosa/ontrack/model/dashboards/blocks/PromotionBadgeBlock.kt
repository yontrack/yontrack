package net.nemerosa.ontrack.model.dashboards.blocks

import net.nemerosa.ontrack.json.asJson
import org.springframework.stereotype.Component

/**
 * A promotion level read in the result of the query, as its image and its name, linked to a
 * promotion run when one is given.
 */
@Component
class PromotionBadgeBlock : AbstractBlock(
    key = "PromotionBadge",
    name = "Promotion badge",
    description = "A promotion level, as its image and its name, linked to the page of a promotion run when " +
            "one is given. The promotion level is an object of the result of the query, which must select " +
            "promotionLevel { id name image } - nothing is shown without its id, and its uploaded image " +
            "is shown only when image is selected. To link the badge, the query must also select the id of " +
            "the promotion run: promotionRuns { id promotionLevel { id name image } }.",
    options = blockOptions {
        schema(
            "promotionLevel",
            mapOf(
                "description" to "The promotion level, as an object of the result of the query with its id, its name and its image: always a binding, never a literal",
                "\$ref" to ViewSchema.ref(ViewSchema.DEF_BINDING),
            ).asJson(),
            required = true,
        )
        schema(
            "promotionRun",
            mapOf(
                "description" to "The promotion run the badge links to, as an object of the result of the query with its id: always a binding, never a literal. Without it, the badge is not a link",
                "\$ref" to ViewSchema.ref(ViewSchema.DEF_BINDING),
            ).asJson(),
        )
    },
)
