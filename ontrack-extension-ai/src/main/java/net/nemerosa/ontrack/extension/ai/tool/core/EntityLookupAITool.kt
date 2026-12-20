package net.nemerosa.ontrack.extension.ai.tool.core

import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.structure.*
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import kotlin.jvm.optionals.getOrNull

/**
 * Looks up a project, a branch, a build, a promotion level or a validation stamp by its name, or a
 * part of it, as the current user: only what the user may see is found.
 *
 * The exact name comes first, through the name lookups of [StructureService] and
 * [BuildDisplayNameService]; then the partial matches, through the [search][SearchService] for the
 * projects, branches and builds, and through the list of the branch for the promotion levels and
 * validation stamps, which are not indexed.
 */
@Component
class EntityLookupAITool(
    private val structureService: StructureService,
    private val searchService: SearchService,
    private val buildDisplayNameService: BuildDisplayNameService,
) : AITool {

    override val name = "yontrack_lookup_entity"

    override val description = """
        Finds a project, a branch, a build, a promotion level or a validation stamp of Yontrack by its
        name or a part of it, among what the user may see. Use it to turn a name the user gives into
        the exact names and IDs a GraphQL query needs. The exact name comes first (`exact: true`), then
        the partial matches, best first. A branch or a build can be narrowed to a `project` (and a
        build to a `branch`), given by their exact names; a promotion level or a validation stamp
        belongs to a branch, so it needs both `project` and `branch`. A build is found by its name or
        its display name (release label). Each match gives its `id`, `name`, `description`, and the
        names of its `project` and `branch`.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "type": {
                    "type": "string",
                    "enum": ["PROJECT", "BRANCH", "BUILD", "PROMOTION_LEVEL", "VALIDATION_STAMP"],
                    "description": "Kind of entity to look for"
                },
                "name": {
                    "type": "string",
                    "minLength": 1,
                    "description": "Name, or part of the name, of the entity"
                },
                "project": {
                    "type": "string",
                    "minLength": 1,
                    "description": "Exact name of the project the entity belongs to"
                },
                "branch": {
                    "type": "string",
                    "minLength": 1,
                    "description": "Exact name of the branch the entity belongs to (with `project`)"
                },
                "limit": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": $MAX_LIMIT,
                    "description": "Maximum number of matches to return, $DEFAULT_LIMIT by default"
                }
            },
            "required": ["type", "name"],
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val type = input.path("type").asString()
        val name = input.path("name").asString().trim()
        val project = input.path("project").takeIf { it.isString }?.asString()
        val branch = input.path("branch").takeIf { it.isString }?.asString()
        val limit = input.path("limit").takeIf { it.isInt }?.asInt() ?: DEFAULT_LIMIT
        if (branch != null && project == null) {
            throw AIToolException("A `branch` is given by its name within a `project`: give the project too.")
        }
        val matches: List<Match> = when (type) {
            "PROJECT" -> projects(name, limit)
            "BRANCH" -> branches(name, project, limit)
            "BUILD" -> builds(name, project, branch, limit)
            "PROMOTION_LEVEL" -> branchItems(type, name, project, branch, limit) { b ->
                structureService.getPromotionLevelListForBranch(b.id).map { it to it.name }
            }

            "VALIDATION_STAMP" -> branchItems(type, name, project, branch, limit) { b ->
                structureService.getValidationStampListForBranch(b.id).map { it to it.name }
            }

            else -> throw AIToolException("Unknown type of entity: $type")
        }
        val distinct = matches.distinctBy { it.entity.id() }.take(limit)
        return mapOf(
            "matches" to distinct.map { it.render() },
        ).asJson()
    }

    private fun projects(name: String, limit: Int): List<Match> {
        val exact = structureService.findProjectByName(name).getOrNull()
        val partial = search(PROJECT_SEARCH_TYPE, SearchResult.SEARCH_RESULT_PROJECT, name, limit)
            .mapNotNull { structureService.findProjectByID(ID.of(it)) }
        return listOfNotNull(exact?.let { Match(it, exact = true) }) + partial.map { Match(it) }
    }

    private fun branches(name: String, project: String?, limit: Int): List<Match> {
        val exact = project?.let { structureService.findBranchByName(it, name).getOrNull() }
        val partial = search(BRANCH_SEARCH_TYPE, SearchResult.SEARCH_RESULT_BRANCH, name, limit, project != null)
            .mapNotNull { structureService.findBranchByID(ID.of(it)) }
            .filter { project == null || it.project.name == project }
        return listOfNotNull(exact?.let { Match(it, exact = true) }) + partial.map { Match(it) }
    }

    private fun builds(name: String, project: String?, branch: String?, limit: Int): List<Match> {
        val exact = when {
            project != null && branch != null ->
                structureService.findBuildByName(project, branch, name).getOrNull()
                    ?: displayName(project, name)?.takeIf { it.branch.name == branch }

            project != null -> displayName(project, name)
            else -> null
        }
        val partial = search(BUILD_SEARCH_TYPE, SearchResult.SEARCH_RESULT_BUILD, name, limit, project != null)
            .mapNotNull { structureService.findBuildByID(ID.of(it)) }
            .filter { project == null || it.project.name == project }
            .filter { branch == null || it.branch.name == branch }
        return listOfNotNull(exact?.let { Match(it, exact = true) }) + partial.map { Match(it) }
    }

    private fun displayName(project: String, name: String): Build? =
        structureService.findProjectByName(project).getOrNull()?.let {
            buildDisplayNameService.findBuildByDisplayName(it, name, onlyDisplayName = false)
        }

    private fun <T : ProjectEntity> branchItems(
        type: String,
        name: String,
        project: String?,
        branch: String?,
        limit: Int,
        items: (Branch) -> List<Pair<T, String>>,
    ): List<Match> {
        if (project == null || branch == null) {
            throw AIToolException(
                "A ${type.lowercase().replace('_', ' ')} belongs to a branch: give the names of the `project` and of the `branch`."
            )
        }
        val parent = structureService.findBranchByName(project, branch).getOrNull()
            ?: throw AIToolException("No branch `$branch` in a project `$project` the user may see.")
        val lower = name.lowercase()
        return items(parent)
            .filter { (_, itemName) -> itemName.lowercase().contains(lower) }
            .sortedWith(
                compareBy<Pair<T, String>> { (_, itemName) -> if (itemName == name) 0 else 1 }
                    .thenBy { (_, itemName) -> if (itemName.lowercase().startsWith(lower)) 0 else 1 }
                    .thenBy { (_, itemName) -> itemName.length }
            )
            .take(limit)
            .map { (item, itemName) -> Match(item, exact = itemName == name) }
    }

    /**
     * IDs of the entities found by the search, best first
     *
     * @param narrowed When the results are filtered afterwards, more are asked for
     */
    private fun search(type: String, key: String, name: String, limit: Int, narrowed: Boolean = false): List<Int> {
        if (name.length < SearchQueryRequest.MIN_QUERY_LENGTH) {
            return emptyList()
        }
        val results = searchService.search(
            SearchQueryRequest(
                query = name,
                types = listOf(type),
                size = if (narrowed) MAX_LIMIT * 2 else limit + 1,
            )
        )
        return results.items.mapNotNull { result ->
            ((result.data?.get(key) as? Map<*, *>)?.get("id") as? Number)?.toInt()
        }
    }

    private inner class Match(
        val entity: ProjectEntity,
        val exact: Boolean = false,
    ) {
        fun render(): Map<String, Any?> {
            val content = linkedMapOf<String, Any?>(
                "type" to entity.projectEntityType.name,
                "id" to entity.id(),
                "name" to entityName(entity),
            )
            if (entity is Build) {
                buildDisplayNameService.getFirstBuildDisplayName(entity)
                    ?.takeIf { it.isNotBlank() && it != entity.name }
                    ?.let { content["displayName"] = it }
            }
            content["description"] = entity.description?.takeIf { it.isNotBlank() }
            if (entity !is Project) {
                content["project"] = entity.project.name
            }
            when (entity) {
                is Branch -> content["disabled"] = entity.isDisabled
                is Build -> content["branch"] = entity.branch.name
                is PromotionLevel -> content["branch"] = entity.branch.name
                is ValidationStamp -> content["branch"] = entity.branch.name
            }
            if (exact) {
                content["exact"] = true
            }
            return content.filterValues { it != null }
        }
    }

    private fun entityName(entity: ProjectEntity): String = when (entity) {
        is Project -> entity.name
        is Branch -> entity.name
        is Build -> entity.name
        is PromotionLevel -> entity.name
        is ValidationStamp -> entity.name
        else -> entity.entityDisplayName
    }

    companion object {
        /** Search result type of the projects */
        const val PROJECT_SEARCH_TYPE = "project"

        /** Search result type of the branches */
        const val BRANCH_SEARCH_TYPE = "branch"

        /** Search result type of the builds */
        const val BUILD_SEARCH_TYPE = "build"

        private const val DEFAULT_LIMIT = 10
        private const val MAX_LIMIT = 50
    }
}
