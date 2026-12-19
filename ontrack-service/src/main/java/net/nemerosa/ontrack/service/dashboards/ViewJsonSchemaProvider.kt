package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.model.dashboards.blocks.BlockService
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchema
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchemaService
import net.nemerosa.ontrack.model.json.schema.AbstractJsonSchemaProvider
import net.nemerosa.ontrack.model.support.EnvService
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * JSON schema of the view of a widget definition, aggregated from every registered block: on the
 * Resources page, and for whoever validates or writes a view.
 */
@Component
class ViewJsonSchemaProvider(
    envService: EnvService,
    private val blockService: BlockService,
) : AbstractJsonSchemaProvider(envService), ViewSchemaService {

    override val key: String = ViewSchema.KEY
    override val title: String = ViewSchema.TITLE
    override val description: String = ViewSchema.DESCRIPTION

    override fun createJsonSchema(): JsonNode = getViewSchema()

    override fun getViewSchema(): JsonNode =
        ViewSchema.create(
            id = id,
            blocks = blockService.findAll(),
        )
}
