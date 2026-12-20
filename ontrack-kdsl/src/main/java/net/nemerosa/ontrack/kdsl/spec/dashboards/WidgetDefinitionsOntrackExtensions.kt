package net.nemerosa.ontrack.kdsl.spec.dashboards

import com.apollographql.apollo.api.Optional
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.kdsl.connector.graphql.GraphQLMissingDataException
import net.nemerosa.ontrack.kdsl.connector.graphql.convert
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.CreateWidgetDefinitionDraftMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.DeleteWidgetDefinitionMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.OpenWidgetDefinitionDraftMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.PublishWidgetDefinitionMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.SaveWidgetDefinitionDraftMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.ShareWidgetDefinitionMutation
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.WidgetDefinitionByIdQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.WidgetDefinitionValidationQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.WidgetDefinitionsQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.fragment.WidgetDefinitionFragment
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.fragment.WidgetDefinitionPayloadFragment
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.fragment.WidgetDefinitionProblemFragment
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionScope
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionState
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionVariableInput
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionVariableTargetsInput
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.WidgetDefinitionVariableType
import net.nemerosa.ontrack.kdsl.connector.graphqlConnector
import net.nemerosa.ontrack.kdsl.spec.Ontrack
import tools.jackson.databind.JsonNode

/**
 * Key of the configurable widget, the one widget which displays a [WidgetDefinition].
 */
const val CONFIGURABLE_WIDGET_KEY = "home/Configurable"

/**
 * Creates a widget definition: a draft, private to this account. Nothing of its content is
 * checked before it is [published][publishWidgetDefinition].
 */
fun Ontrack.createWidgetDefinitionDraft(content: WidgetDefinitionContent): WidgetDefinition =
    graphqlConnector.mutate(
        CreateWidgetDefinitionDraftMutation(
            name = content.name,
            description = content.description,
            query = content.query,
            variables = content.variables.map { it.toInput() },
            view = Optional.presentIfNotNull(content.view),
        )
    ) { it?.createWidgetDefinitionDraft?.widgetDefinitionPayloadFragment?.userErrors() }
        ?.createWidgetDefinitionDraft?.widgetDefinitionPayloadFragment
        .definition("Did not get back the created draft")

/**
 * Overwrites the content of a draft, without any check.
 *
 * @param id ID of the draft
 */
fun Ontrack.saveWidgetDefinitionDraft(id: String, content: WidgetDefinitionContent): WidgetDefinition =
    graphqlConnector.mutate(
        SaveWidgetDefinitionDraftMutation(
            id = id,
            name = content.name,
            description = content.description,
            query = content.query,
            variables = content.variables.map { it.toInput() },
            view = Optional.presentIfNotNull(content.view),
        )
    ) { it?.saveWidgetDefinitionDraft?.widgetDefinitionPayloadFragment?.userErrors() }
        ?.saveWidgetDefinitionDraft?.widgetDefinitionPayloadFragment
        .definition("Did not get back the saved draft")

/**
 * Opens a draft on a published definition, which is left as it is until the draft is published.
 * There is one draft per definition: the one this account already opened is returned.
 *
 * @param id ID of the published definition
 * @return The draft, whose ID is not the one of the definition
 */
fun Ontrack.openWidgetDefinitionDraft(id: String): WidgetDefinition =
    graphqlConnector.mutate(
        OpenWidgetDefinitionDraftMutation(id)
    ) { it?.openWidgetDefinitionDraft?.widgetDefinitionPayloadFragment?.userErrors() }
        ?.openWidgetDefinitionDraft?.widgetDefinitionPayloadFragment
        .definition("Did not get back the opened draft")

/**
 * Publishes a draft. A draft opened on a published definition replaces the content of that
 * definition, which keeps its ID.
 *
 * @param id ID of the draft
 * @return The published definition
 * @throws WidgetDefinitionProblemsException If the content of the draft has problems: it stays a draft
 */
fun Ontrack.publishWidgetDefinition(id: String): WidgetDefinition =
    graphqlConnector.mutate(
        PublishWidgetDefinitionMutation(id)
    ) {
        val payload = it?.publishWidgetDefinition?.widgetDefinitionPayloadFragment
        val problems = payload?.problems
        if (!problems.isNullOrEmpty()) {
            throw WidgetDefinitionProblemsException(
                problems.map { problem -> problem.widgetDefinitionProblemFragment.toProblem() }
            )
        }
        payload?.userErrors()
    }
        ?.publishWidgetDefinition?.widgetDefinitionPayloadFragment
        .definition("Did not get back the published definition")

/**
 * Shares a private published definition with every user. This cannot be undone.
 */
fun Ontrack.shareWidgetDefinition(id: String): WidgetDefinition =
    graphqlConnector.mutate(
        ShareWidgetDefinitionMutation(id)
    ) { it?.shareWidgetDefinition?.widgetDefinitionPayloadFragment?.userErrors() }
        ?.shareWidgetDefinition?.widgetDefinitionPayloadFragment
        .definition("Did not get back the shared definition")

/**
 * Deletes a definition, or a draft. A definition placed on at least one dashboard is not deleted.
 */
fun Ontrack.deleteWidgetDefinition(id: String) {
    graphqlConnector.mutate(
        DeleteWidgetDefinitionMutation(id)
    ) { it?.deleteWidgetDefinition?.payloadInterfaceUserErrors?.convert() }
}

/**
 * The definitions this account can see, sorted by name: the shared ones, its own private ones
 * and its own drafts.
 *
 * @param state Keeps only the definitions in this state
 * @param scope Keeps only the definitions with this scope
 */
fun Ontrack.widgetDefinitions(
    state: WidgetDefinitionState? = null,
    scope: WidgetDefinitionScope? = null,
): List<WidgetDefinition> =
    graphqlConnector.query(
        WidgetDefinitionsQuery(
            state = Optional.presentIfNotNull(state),
            scope = Optional.presentIfNotNull(scope),
        )
    )?.widgetDefinitions
        ?.map { it.widgetDefinitionFragment.toWidgetDefinition() }
        ?: emptyList()

/**
 * Gets a definition by ID, `null` when it does not exist or when this account cannot see it.
 */
fun Ontrack.findWidgetDefinition(id: String): WidgetDefinition? =
    graphqlConnector.query(WidgetDefinitionByIdQuery(id))
        ?.widgetDefinition
        ?.widgetDefinitionFragment
        ?.toWidgetDefinition()

/**
 * Checks a content the way a publication does, without saving nor publishing anything.
 *
 * @return The problems of the content, none when it can be published
 */
fun Ontrack.validateWidgetDefinition(content: WidgetDefinitionContent): List<WidgetDefinitionProblem> =
    graphqlConnector.query(
        WidgetDefinitionValidationQuery(
            name = content.name,
            description = content.description,
            query = content.query,
            variables = content.variables.map { it.toInput() },
            view = Optional.presentIfNotNull(content.view),
        )
    )?.widgetDefinitionValidation
        ?.problems
        ?.map { it.widgetDefinitionProblemFragment.toProblem() }
        ?: throw GraphQLMissingDataException("Did not get back the validation of the widget definition")

/**
 * A configurable widget, to put in the widgets of [saveDashboard].
 *
 * @param definition ID of a published definition this account can see
 * @param variables Values of the variables the definition declares, by name
 */
fun configurableWidget(
    uuid: String,
    definition: String,
    variables: Map<String, Any?> = emptyMap(),
    layout: DashboardWidgetLayout = DashboardWidgetLayout(x = 0, y = 0, w = 12, h = 20),
) = DashboardWidget(
    uuid = uuid,
    key = CONFIGURABLE_WIDGET_KEY,
    config = mapOf(
        "definition" to definition,
        "variables" to variables,
    ).asJson(),
    layout = layout,
)

/**
 * What a widget definition is made of. This is all that leaves an instance when a dashboard is
 * exported.
 *
 * @property query GraphQL query
 * @property view How the result of the query is displayed: `{"version": 1, "blocks": [...]}`
 */
data class WidgetDefinitionContent(
    val name: String,
    val description: String = "",
    val query: String = "",
    val variables: List<WidgetDefinitionVariable> = emptyList(),
    val view: JsonNode? = null,
)

/**
 * Variable declared by a widget definition.
 *
 * @property name Name of the variable. For any type but an entity, also the variable of the
 * GraphQL query which receives the value.
 * @property targets For an entity, the variables of the GraphQL query which receive each part of
 * the value
 */
data class WidgetDefinitionVariable(
    val name: String,
    val label: String,
    val type: WidgetDefinitionVariableType,
    val required: Boolean = false,
    val default: JsonNode? = null,
    val choices: List<String>? = null,
    val targets: WidgetDefinitionVariableTargets? = null,
)

data class WidgetDefinitionVariableTargets(
    val project: String? = null,
    val branch: String? = null,
    val name: String? = null,
)

/**
 * A widget definition, as this account sees it.
 *
 * @property draftOf For a draft opened on a published definition, the ID of that definition
 * @property draftId For a published definition, the ID of the draft this account has opened on it
 * @property owner Full name of the account owning the definition, `null` when it does not exist
 * any longer
 */
data class WidgetDefinition(
    val id: String,
    val content: WidgetDefinitionContent,
    val state: WidgetDefinitionState,
    val scope: WidgetDefinitionScope,
    val draftOf: String?,
    val draftId: String?,
    val owner: String?,
    val authorizations: WidgetDefinitionAuthorizations,
) {
    val name: String get() = content.name
}

/**
 * What this account can do with a widget definition.
 */
data class WidgetDefinitionAuthorizations(
    val edit: Boolean,
    val share: Boolean,
    val delete: Boolean,
)

/**
 * One reason why the content of a widget definition cannot be published.
 *
 * @property location JSON Pointer into the content: `/query`, `/view/blocks/0/type`
 */
data class WidgetDefinitionProblem(
    val location: String,
    val code: WidgetDefinitionProblemCode,
    val message: String,
    val line: Int?,
    val column: Int?,
)

/**
 * A draft was not published because of its content.
 */
class WidgetDefinitionProblemsException(
    val problems: List<WidgetDefinitionProblem>,
) : RuntimeException(
    "The widget definition was not published:\n" +
            problems.joinToString("\n") { "* ${it.location} [${it.code}] ${it.message}" }
)

private fun WidgetDefinitionPayloadFragment.userErrors() = payloadInterfaceUserErrors.convert()

private fun WidgetDefinitionPayloadFragment?.definition(missing: String): WidgetDefinition =
    this?.widgetDefinition?.widgetDefinitionFragment?.toWidgetDefinition()
        ?: throw GraphQLMissingDataException(missing)

private fun WidgetDefinitionVariable.toInput() = WidgetDefinitionVariableInput(
    name = name,
    label = label,
    type = type,
    required = Optional.present(required),
    default = Optional.presentIfNotNull(default),
    choices = Optional.presentIfNotNull(choices),
    targets = Optional.presentIfNotNull(
        targets?.let {
            WidgetDefinitionVariableTargetsInput(
                project = Optional.presentIfNotNull(it.project),
                branch = Optional.presentIfNotNull(it.branch),
                name = Optional.presentIfNotNull(it.name),
            )
        }
    ),
)

private fun WidgetDefinitionProblemFragment.toProblem() = WidgetDefinitionProblem(
    location = location,
    code = code,
    message = message,
    line = line,
    column = column,
)

private fun WidgetDefinitionFragment.toWidgetDefinition() = WidgetDefinition(
    id = id,
    content = WidgetDefinitionContent(
        name = name,
        description = description,
        query = query,
        variables = variables.map {
            WidgetDefinitionVariable(
                name = it.name,
                label = it.label,
                type = it.type,
                required = it.required,
                default = it.default,
                choices = it.choices,
                targets = it.targets?.let { targets ->
                    WidgetDefinitionVariableTargets(
                        project = targets.project,
                        branch = targets.branch,
                        name = targets.name,
                    )
                },
            )
        },
        view = view,
    ),
    state = state,
    scope = scope,
    draftOf = draftOf,
    draftId = draft?.id,
    owner = owner?.fullName,
    authorizations = WidgetDefinitionAuthorizations(
        edit = authorizations.edit,
        share = authorizations.share,
        delete = authorizations.delete,
    ),
)
