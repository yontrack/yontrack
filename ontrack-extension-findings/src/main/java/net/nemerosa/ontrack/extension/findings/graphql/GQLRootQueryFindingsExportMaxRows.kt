package net.nemerosa.ontrack.extension.findings.graphql

import graphql.Scalars
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLNonNull
import net.nemerosa.ontrack.extension.findings.export.FindingsExportService
import net.nemerosa.ontrack.graphql.schema.GQLRootQuery
import org.springframework.stereotype.Component

/**
 * `findingsExportMaxRows`: the maximum number of findings in an export, so that a findings page can
 * warn before downloading a truncated one.
 */
@Component
class GQLRootQueryFindingsExportMaxRows(
    private val findingsExportService: FindingsExportService,
) : GQLRootQuery {

    override fun getFieldDefinition(): GraphQLFieldDefinition =
        GraphQLFieldDefinition.newFieldDefinition()
            .name("findingsExportMaxRows")
            .description(
                "Maximum number of findings in an export of the findings of a project or of a build, " +
                        "whatever its format: beyond it, the export is truncated."
            )
            .type(GraphQLNonNull(Scalars.GraphQLInt))
            .dataFetcher { findingsExportService.maxRows }
            .build()
}
