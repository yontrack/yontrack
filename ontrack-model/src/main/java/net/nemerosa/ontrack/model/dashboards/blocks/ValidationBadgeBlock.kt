package net.nemerosa.ontrack.model.dashboards.blocks

import net.nemerosa.ontrack.json.asJson
import org.springframework.stereotype.Component

/**
 * A validation stamp and the status of one of its runs, both read in the result of the query,
 * linked to the validation run when one is given.
 */
@Component
class ValidationBadgeBlock : AbstractBlock(
    key = "ValidationBadge",
    name = "Validation badge",
    description = "The status of a validation run: the image and the name of its validation stamp, and its " +
            "status, linked to the page of the validation run when one is given. The validation stamp is an " +
            "object of the result of the query, which must select validationStamp { id name image } - " +
            "nothing is shown without its id, and its uploaded image is shown only when image is selected; " +
            "dataType { descriptor { id } } may be added, for the icon of a stamp without an image. The " +
            "status is the statusID object of a status of the run: the query must select " +
            "lastStatus { statusID { id name } }, and without a status the badge reads \"No run\". To link " +
            "the badge, the query must also select the id of the validation run: " +
            "validationRuns { id lastStatus { statusID { id name } } validationStamp { id name image } }.",
    options = blockOptions {
        schema(
            "validationStamp",
            mapOf(
                "description" to "The validation stamp, as an object of the result of the query with its id, its name and its image: always a binding, never a literal",
                "\$ref" to ViewSchema.ref(ViewSchema.DEF_BINDING),
            ).asJson(),
            required = true,
        )
        schema(
            "status",
            mapOf(
                "description" to "The status to show, as the statusID object of a status of a validation run, with its id and its name - or the status holding it: always a binding, never a literal. Without it, the badge reads \"No run\"",
                "\$ref" to ViewSchema.ref(ViewSchema.DEF_BINDING),
            ).asJson(),
        )
        schema(
            "validationRun",
            mapOf(
                "description" to "The validation run the badge links to, as an object of the result of the query with its id: always a binding, never a literal. Without it, the badge is not a link",
                "\$ref" to ViewSchema.ref(ViewSchema.DEF_BINDING),
            ).asJson(),
        )
    },
)
