package net.nemerosa.ontrack.graphql.dashboards

import net.nemerosa.ontrack.common.UserException
import net.nemerosa.ontrack.graphql.DeletionPayload
import net.nemerosa.ontrack.graphql.payloads.PayloadInterface
import net.nemerosa.ontrack.graphql.payloads.PayloadUserError
import net.nemerosa.ontrack.graphql.payloads.toPayloadErrors
import net.nemerosa.ontrack.model.dashboards.*
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.NullNode

@Controller
class WidgetDefinitionController(
    private val widgetDefinitionService: WidgetDefinitionService,
    private val widgetDefinitionValidationService: WidgetDefinitionValidationService,
) {

    /**
     * The checks of a publication, on a content which is neither saved nor published.
     */
    @QueryMapping
    fun widgetDefinitionValidation(@Argument input: WidgetDefinitionValidationInput): WidgetDefinitionValidation =
        WidgetDefinitionValidation(
            widgetDefinitionValidationService.validate(
                WidgetDefinitionContent(
                    name = input.name,
                    description = input.description,
                    query = input.query,
                    variables = input.variables,
                    view = input.view ?: NullNode.instance,
                )
            )
        )

    @QueryMapping
    fun widgetDefinitions(
        @Argument state: WidgetDefinitionState?,
        @Argument scope: WidgetDefinitionScope?,
    ): List<WidgetDefinition> = widgetDefinitionService.findDefinitions(state = state, scope = scope)

    @QueryMapping
    fun widgetDefinition(@Argument id: String): WidgetDefinition? = widgetDefinitionService.findDefinition(id)

    @SchemaMapping
    fun authorizations(definition: WidgetDefinition): WidgetDefinitionAuthorizations =
        widgetDefinitionService.getAuthorizations(definition)

    @SchemaMapping
    fun owner(definition: WidgetDefinition): WidgetDefinitionOwner? =
        widgetDefinitionService.getOwner(definition)

    @SchemaMapping
    fun draft(definition: WidgetDefinition): WidgetDefinition? =
        definition.takeIf { it.state == WidgetDefinitionState.PUBLISHED }
            ?.let { widgetDefinitionService.findDraftOf(it.id) }

    @SchemaMapping
    fun view(definition: WidgetDefinition): JsonNode? = definition.view.takeIf { !it.isNull }

    @MutationMapping
    fun createWidgetDefinitionDraft(@Argument input: CreateWidgetDefinitionDraftInput): WidgetDefinitionPayload =
        payload {
            widgetDefinitionService.createDraft(
                WidgetDefinitionContent(
                    name = input.name,
                    description = input.description,
                    query = input.query,
                    variables = input.variables,
                    view = input.view ?: NullNode.instance,
                )
            )
        }

    @MutationMapping
    fun saveWidgetDefinitionDraft(@Argument input: SaveWidgetDefinitionDraftInput): WidgetDefinitionPayload =
        payload {
            widgetDefinitionService.saveDraft(
                id = input.id,
                content = WidgetDefinitionContent(
                    name = input.name,
                    description = input.description,
                    query = input.query,
                    variables = input.variables,
                    view = input.view ?: NullNode.instance,
                )
            )
        }

    @MutationMapping
    fun openWidgetDefinitionDraft(@Argument input: WidgetDefinitionIdInput): WidgetDefinitionPayload =
        payload { widgetDefinitionService.openDraft(input.id) }

    @MutationMapping
    fun publishWidgetDefinition(@Argument input: WidgetDefinitionIdInput): WidgetDefinitionPayload =
        payload { widgetDefinitionService.publish(input.id) }

    @MutationMapping
    fun shareWidgetDefinition(@Argument input: WidgetDefinitionIdInput): WidgetDefinitionPayload =
        payload { widgetDefinitionService.share(input.id) }

    @MutationMapping
    fun deleteWidgetDefinition(@Argument input: WidgetDefinitionIdInput): DeletionPayload =
        try {
            widgetDefinitionService.delete(input.id)
            DeletionPayload()
        } catch (any: UserException) {
            DeletionPayload(any.toPayloadErrors())
        }

    private fun payload(code: () -> WidgetDefinition): WidgetDefinitionPayload =
        try {
            WidgetDefinitionPayload(widgetDefinition = code())
        } catch (invalid: WidgetDefinitionInvalidException) {
            WidgetDefinitionPayload(invalid.toPayloadErrors(), problems = invalid.problems)
        } catch (any: UserException) {
            WidgetDefinitionPayload(any.toPayloadErrors())
        }

}

data class CreateWidgetDefinitionDraftInput(
    val name: String,
    val description: String,
    val query: String,
    val variables: List<WidgetDefinitionVariable>,
    val view: JsonNode?,
)

data class SaveWidgetDefinitionDraftInput(
    val id: String,
    val name: String,
    val description: String,
    val query: String,
    val variables: List<WidgetDefinitionVariable>,
    val view: JsonNode?,
)

data class WidgetDefinitionValidationInput(
    val name: String,
    val description: String,
    val query: String,
    val variables: List<WidgetDefinitionVariable>,
    val view: JsonNode?,
)

/**
 * @property problems Every problem of the content, none when it can be published
 */
class WidgetDefinitionValidation(
    val problems: List<WidgetDefinitionProblem>,
) {
    val valid: Boolean get() = problems.isEmpty()
}

/**
 * Input of the mutations which only take the ID of a widget definition.
 */
data class WidgetDefinitionIdInput(
    val id: String,
)

class WidgetDefinitionPayload(
    errors: List<PayloadUserError>? = null,
    val widgetDefinition: WidgetDefinition? = null,
    val problems: List<WidgetDefinitionProblem>? = null,
) : PayloadInterface(errors)
