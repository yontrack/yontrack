package net.nemerosa.ontrack.service.dashboards

import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionValidationService
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionValidator
import org.springframework.stereotype.Service

/**
 * Checks the name itself, and leaves the query and the view to the [validators]: all of them
 * run, whatever the others found.
 *
 * The problems are sorted the way the content is written: name, query, variables, view.
 */
@Service
class WidgetDefinitionValidationServiceImpl(
    private val validators: List<WidgetDefinitionValidator>,
) : WidgetDefinitionValidationService {

    override fun validate(content: WidgetDefinitionContent): List<WidgetDefinitionProblem> {
        val name = if (content.name.isBlank()) {
            listOf(
                WidgetDefinitionProblem(
                    location = WidgetDefinitionProblem.NAME,
                    code = WidgetDefinitionProblemCode.NAME_REQUIRED,
                    message = "A widget definition needs a name to be published.",
                )
            )
        } else {
            emptyList()
        }
        return (name + validators.flatMap { it.validate(content) })
            .sortedBy { problem ->
                PARTS.indexOfFirst { problem.location == it || problem.location.startsWith("$it/") }
            }
    }

    companion object {
        private val PARTS = listOf(
            WidgetDefinitionProblem.NAME,
            WidgetDefinitionProblem.QUERY,
            WidgetDefinitionProblem.VARIABLES,
            WidgetDefinitionProblem.VIEW,
        )
    }

}
