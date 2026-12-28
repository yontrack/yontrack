package net.nemerosa.ontrack.extension.ai.chat

import net.nemerosa.ontrack.extension.ai.agent.AgentChannel
import net.nemerosa.ontrack.extension.ai.docs.DocsReadAITool
import net.nemerosa.ontrack.extension.ai.docs.DocsSearchAITool
import net.nemerosa.ontrack.extension.ai.session.AIAssistantDefinition
import net.nemerosa.ontrack.extension.ai.session.AIAssistantSessionContext
import net.nemerosa.ontrack.extension.ai.widgets.WidgetListBlocksAITool
import net.nemerosa.ontrack.model.exceptions.InputException
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.BuildDisplayNameService
import net.nemerosa.ontrack.model.structure.ID as EntityID
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.model.structure.StructureService
import net.nemerosa.ontrack.model.structure.ValidationStamp
import org.springframework.stereotype.Component

/**
 * The chat (#2309): answers the questions of the user about the data of this Yontrack instance,
 * with the read tools of the MCP server of Yontrack - and makes changes with its write tools (#2311),
 * when the write mode of the user on the [chat channel][AgentChannel.CHAT] allows it: each one waits
 * for the approval of the user in `confirm`, on a card of the conversation.
 *
 * A conversation is about no context: it carries across pages. Each message may be sent with the
 * page the user is on - a project, a branch, a build, a promotion level or a validation stamp,
 * by its [type][ProjectEntityType] and its ID - which the model is told about for the turn of
 * that message only.
 */
@Component
class ChatAIAssistantDefinition(
    private val structureService: StructureService,
    private val buildDisplayNameService: BuildDisplayNameService,
) : AIAssistantDefinition {

    override val id = ID

    override val name = "Chat"

    override val scope = SCOPE

    override val systemPrompt = """
        You answer the questions of the user about the data of this Yontrack instance: its projects,
        branches, builds, promotions, validations, deployments and changes. Read the data with your
        tools, as the user: never answer from memory, and never guess. You also answer their
        questions about how to use, set up and configure Yontrack, from its documentation.

        - Answer in Markdown: short paragraphs, lists, and a table for several items with several
          attributes. Never write HTML.
        - Link every entity you mention to its Yontrack page, with a relative URL - /project/<id>,
          /branch/<id>, /build/<id>, /promotionLevel/<id>, /validationStamp/<id> - such as
          [1.2.0](/build/123). Display the `displayName` of an entity rather than its `name` when
          it has one.
        - When you need the same data for several entities, prefer one `graphql_query` to calling a
          specific tool in a loop. Search and describe the GraphQL schema with the schema tools
          before writing a query: never guess a field.
        - Never invent a figure, a name or a status. Say when the data is missing, when a tool
          fails, or when the user cannot see something.
        - Use `${RenderChartAITool.NAME}` whenever a trend over time or a distribution across categories
          is asked for: a line chart for a trend, a bar or a pie chart for a distribution. One chart
          per question, unless asked otherwise. The chart reads its data itself, live: never write its
          data in your reply, comment on it in a few words.
        - For a question about how to do something in Yontrack, what a feature is, or how to configure
          it, search the documentation of this version with `${DocsSearchAITool.NAME}`, read what you need
          with `${DocsReadAITool.NAME}`, and answer from it, citing the pages you used as links to their
          `url`. Never invent a configuration property, a CasC key, a GraphQL field or a templating
          function: look it up. For a question about the data, use the data tools.
        - Be concise: answer the question, then stop.
        - Change something only when the user asks for it, with your write tools, if you have any - one
          change per call, with the names of the entities. In confirm mode, the change waits for the
          approval of the user on a card of the conversation: say so in one sentence and stop - you will
          be told whether it was made. Without write tools, say that the chat is read-only for the user,
          and that the write mode of the chat is set in their profile.

        The page the user is on when they send a message, if any, is given after these
        instructions: "this build", "this branch" and the like refer to it.
    """.trimIndent()

    /**
     * The read tools of the MCP server, but for those with no meaning in the UI, the tools to
     * explore the GraphQL schema, and the charts (#2310).
     */
    override val tools = TOOLS

    override val oneSessionPerContext = false

    /** The writes go through the chat channel, with its own mode (#2311) */
    override val writeChannel = AgentChannel.CHAT

    /** The write tools of the MCP server (#2311) */
    override val writeTools = WRITE_TOOLS

    /** The full page of the conversation, which the agent actions link to */
    override fun sessionPath(sessionId: String): String = "/ai/chat/$sessionId"

    /**
     * A conversation is not tied to a page.
     */
    override fun checkContext(context: AIAssistantSessionContext?) {
        if (context != null) {
            throw ChatContextException("A conversation of the chat is about no context: the page goes with each message.")
        }
    }

    /**
     * A message is about a page showing a project entity.
     */
    override fun checkMessageContext(context: AIAssistantSessionContext) {
        if (context.type !in CONTEXT_TYPES) {
            throw ChatContextException("A message of the chat is about one of ${CONTEXT_TYPES.joinToString()}, not `${context.type}`.")
        }
        if ((context.id.toIntOrNull() ?: 0) <= 0) {
            throw ChatContextException("The ID of the context of a message of the chat is a number, not `${context.id}`.")
        }
    }

    /**
     * The page the user is on: facts only, read as the user - an entity the user cannot see is
     * not described.
     */
    override fun contextPrompt(context: AIAssistantSessionContext): String? {
        val type = CONTEXT_TYPES.firstOrNull { it == context.type }?.let { ProjectEntityType.valueOf(it) } ?: return null
        val id = context.id.toIntOrNull() ?: return null
        val entity = type.getFindEntityFn(structureService).apply(EntityID.of(id))
            ?: return "The page the user is on shows a ${type.displayName} which does not exist, or the user cannot see it."
        return "The user is on the page of ${describe(entity)}. For the tools, it is the ${type.name} with ID $id."
    }

    private fun describe(entity: ProjectEntity): String = when (entity) {
        is Project -> "the project `${entity.name}` (/project/${entity.id})"
        is Branch -> "the branch `${entity.name}` of the project `${entity.project.name}` (/branch/${entity.id})"
        is Build -> {
            val displayName = buildDisplayNameService.getFirstBuildDisplayName(entity)
                ?.takeIf { it != entity.name }
                ?.let { ", displayed as `$it`" }
                ?: ""
            "the build `${entity.name}`$displayName of the branch `${entity.branch.name}` of the project `${entity.project.name}` (/build/${entity.id})"
        }

        is PromotionLevel -> "the promotion level `${entity.name}` of the branch `${entity.branch.name}` of the project `${entity.project.name}` (/promotionLevel/${entity.id})"
        is ValidationStamp -> "the validation stamp `${entity.name}` of the branch `${entity.branch.name}` of the project `${entity.project.name}` (/validationStamp/${entity.id})"
        else -> "the ${entity.projectEntityType.displayName} ${entity.id}"
    }

    companion object {
        /** ID of the assistant */
        const val ID = "chat"

        /** Scope of the chat: "when allowed" is when the write mode of the chat channel allows writes (#2311). */
        const val SCOPE = "answering questions about the data in this Yontrack instance (projects, branches, " +
                "builds, promotions, validations, deployments, changes), answering questions about how to use " +
                "and configure Yontrack from its documentation, and, when allowed, making changes to it " +
                "through your tools"

        /** Context of a message: a project */
        const val PROJECT = "PROJECT"

        /** Context of a message: a branch */
        const val BRANCH = "BRANCH"

        /** Context of a message: a build */
        const val BUILD = "BUILD"

        /** Context of a message: a promotion level */
        const val PROMOTION_LEVEL = "PROMOTION_LEVEL"

        /** Context of a message: a validation stamp */
        const val VALIDATION_STAMP = "VALIDATION_STAMP"

        /** Types of the context of a message, the names of their [ProjectEntityType] */
        val CONTEXT_TYPES = listOf(PROJECT, BRANCH, BUILD, PROMOTION_LEVEL, VALIDATION_STAMP)

        /** Tools of the chat */
        val TOOLS = listOf(
            "list_projects",
            "list_branches",
            "list_builds",
            "find_build",
            "get_build_duration",
            "list_validation_stamps",
            "get_validation_runs",
            "list_promotion_levels",
            "get_promotion_runs",
            "get_build_links",
            "search",
            "search_commits",
            "search_issues",
            "build_readiness",
            "changes_since_deployed",
            "deployments",
            "dependency_builds_at_level",
            "graphql_query",
            "graphql_search_schema",
            "graphql_describe_type",
            // The documentation of this version (#2313)
            DocsSearchAITool.NAME,
            DocsReadAITool.NAME,
            // Charts (#2310): the options of the chart blocks, and the chart itself
            WidgetListBlocksAITool.NAME,
            RenderChartAITool.NAME,
        )

        /** Write tools of the chat: those of the MCP server (#2311) */
        val WRITE_TOOLS = listOf(
            "create_project",
            "create_branch",
            "create_build",
            "create_validation_stamp",
            "create_validation_run",
            "create_promotion_level",
            "promote_build",
            "set_build_links",
        )
    }
}

/**
 * A conversation or a message of the chat cannot be about this context.
 */
class ChatContextException(message: String) : InputException(message)
