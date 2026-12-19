package net.nemerosa.ontrack.graphql.dashboards

import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionValidator
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.springframework.beans.factory.ObjectProvider
import org.springframework.graphql.execution.GraphQlSource
import org.springframework.stereotype.Component

/**
 * Checks the query of a widget definition against the running GraphQL schema and the configured
 * limits (`ontrack.config.graphql.limits`), both read at each call.
 *
 * The schema is looked up when it is needed: it is built from the controllers, which themselves
 * need the validation.
 */
@Component
class WidgetDefinitionQueryValidator(
    private val graphQlSource: ObjectProvider<GraphQlSource>,
    private val ontrackConfigProperties: OntrackConfigProperties,
) : WidgetDefinitionValidator {

    override fun validate(content: WidgetDefinitionContent): List<WidgetDefinitionProblem> =
        WidgetDefinitionQueryValidation(
            schema = graphQlSource.getObject().schema(),
            limits = ontrackConfigProperties.graphql.limits,
        ).validate(content.query, content.variables)

}
