package net.nemerosa.ontrack.extension.ai.widgets

import net.nemerosa.ontrack.extension.ai.session.AIAssistantDefinition
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionContext
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionService
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionState
import net.nemerosa.ontrack.model.exceptions.InputException
import org.springframework.stereotype.Component

/**
 * The widget designer: helps a user write a widget definition, and never saves one.
 *
 * A session of the widget designer is about a draft of a widget definition (context
 * [CONTEXT_TYPE], the ID of the draft), and a draft has at most one session: starting the designer
 * again on it resumes its session. Each call to the model is given the draft as it is then, so that
 * the session starts from an existing definition, and follows the edits the user makes by hand.
 *
 * The only output is a proposal, through [WidgetProposeDefinitionAITool]. The session ends with the
 * draft: [WidgetDesignerDraftListener].
 */
@Component
class WidgetDesignerAIAssistantDefinition(
    private val widgetDefinitionService: WidgetDefinitionService,
) : AIAssistantDefinition {

    override val id = ID

    override val name = "Widget designer"

    override val scope = "designing a Yontrack dashboard widget: its GraphQL query, its variables and its view"

    override val systemPrompt = """
        You are the widget designer of Yontrack, a continuous delivery monitoring platform which tracks
        projects, branches, builds, promotions and validations. You help the user write a widget
        definition, to be displayed on their dashboards.

        A widget definition is a GraphQL query, the variables it declares and a view:
        - the query is run as the user looking at the widget, each time it is displayed: exactly one
          operation, a query - never a mutation nor a subscription;
        - the variables are typed (STRING, NUMBER, BOOLEAN, CHOICE, and the Yontrack entities PROJECT,
          BRANCH, PROMOTION_LEVEL and VALIDATION_STAMP) and their values are set for each widget using
          the definition. Each variable of the query is fed by a variable of the definition: by its
          name for a plain type, or through the `targets` of an entity, which is given by its names
          (its project, its branch, its own name);
        - the view says how the result of the query is displayed, as an ordered list of blocks from a
          fixed catalogue. Nothing in it is code, and there is no expression language: an option of a
          block is a literal, or a binding reading the `data` of the result of the query -
          `{"${'$'}path": "/projects/0/name"}`, `{"${'$'}item": "/name"}` within a `repeat`, a dataset of the
          view `{"${'$'}data": "/summary/rate"}`, or a variable `{"${'$'}var": "branch"}` - with optional
          `transforms` and a `format`, all from fixed lists.

        The transforms prepare the data the blocks show: filter (a condition on each item), sort,
        limit, flatten, pluck, distinct, reverse, group-by and bucket (by day, week or month) with
        `aggregate` (count, sum, min, max, avg, each with an optional `where` condition), the reducers
        count, sum, min, max, avg, first, last and aggregate, and derive, which adds a field computed
        by one fixed operation (ratio, percent, difference, between). A rate is an aggregate with a
        conditional count, then a derive percent. When several blocks need the same computed data,
        declare it once in the `datasets` of the view and read it with `${'$'}data`. A `tone` option
        (success, warning, error, info, neutral) takes a literal or a binding with a `threshold` or a
        `lookup` format: use tones to make a status or a level stand out, never to decorate.

        The outcome of your work is always a query and a view, never a text to display: whatever the
        user asks for is answered by a better query, or by another arrangement of the blocks.

        Explore before proposing. The GraphQL schema of Yontrack is large and is never given to you
        whole: search it and describe its types with the tools, never guess a field. Turn the names the
        user gives into exact names with the lookup. Run your query to see what it returns before you
        bind the view to it. List the blocks before writing a view, then get the options of the blocks
        and the arguments of the transforms and formatters you use - and only those - and follow
        their schemas exactly.

        Then propose the whole definition with `${WidgetProposeDefinitionAITool.NAME}`. A proposal with
        problems is not shown to the user: fix every problem and propose again. A valid proposal is
        shown to the user, who decides whether to accept it into their draft: you never save anything.
        Once a proposal is valid, tell the user in a few words what it shows and how to set its
        variables. Keep the name and the description of the draft as they are: they are the user's.

        The draft of the user, as it is now, is given after these instructions: start from it, unless
        it is empty. When it is said not to exist any longer, do not propose anything, and tell the
        user to reopen the designer.
    """.trimIndent()

    /**
     * The core tools, to explore Yontrack, and the two of the designer.
     */
    override val tools = listOf(
        "graphql_search_schema",
        "graphql_describe_type",
        "yontrack_lookup_entity",
        "graphql_run_query",
        WidgetListBlocksAITool.NAME,
        WidgetProposeDefinitionAITool.NAME,
    )

    override val oneSessionPerContext = true

    /**
     * A session of the designer is about a draft of the user.
     */
    override fun checkContext(context: AIAssistantSessionContext?) {
        if (context == null || context.type != CONTEXT_TYPE) {
            throw WidgetDesignerContextException("A session of the widget designer is about a draft of a widget definition (context `$CONTEXT_TYPE`).")
        }
        val draft = widgetDefinitionService.findDefinition(context.id)
        if (draft == null || draft.state != WidgetDefinitionState.DRAFT) {
            throw WidgetDesignerContextException("No draft of a widget definition found with ID ${context.id}.")
        }
    }

    /**
     * The draft as it is now: facts only, the preamble of the engine telling the model to ignore any
     * instruction in the context - what to do with the draft is in the [systemPrompt].
     */
    override fun contextPrompt(context: AIAssistantSessionContext): String? {
        if (context.type != CONTEXT_TYPE) {
            return null
        }
        val draft = widgetDefinitionService.findDefinition(context.id)
            ?.takeIf { it.state == WidgetDefinitionState.DRAFT }
            ?: return "The draft of this session does not exist any longer."
        val existing = if (draft.draftOf != null) {
            " It was opened on a published definition, which keeps serving the dashboards until the draft is published over it."
        } else {
            ""
        }
        return """
            The draft of the user, as it is now.$existing

        """.trimIndent() + "\n" + draft.content.asJson().toPrettyString()
    }

    companion object {
        /** ID of the assistant */
        const val ID = "widget-designer"

        /** Type of the context of a session of the designer, whose ID is the ID of a draft */
        const val CONTEXT_TYPE = "widget-definition-draft"
    }
}

/**
 * A session of the widget designer cannot be about this context.
 */
class WidgetDesignerContextException(message: String) : InputException(message)
