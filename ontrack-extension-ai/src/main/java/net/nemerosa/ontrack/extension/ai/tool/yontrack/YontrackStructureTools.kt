package net.nemerosa.ontrack.extension.ai.tool.yontrack

import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.arrayOrEmpty
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.first
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.optionalInt
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.optionalText
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.StructureService
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.NullNode
import java.time.Duration
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.util.*

/**
 * The tools of the `yontrack-mcp` sidecar reading the structure - projects, branches, builds,
 * promotion levels and runs, validation stamps and runs, build links - with the same names, inputs
 * and outputs (#2303). Each runs the query of the sidecar, in-process, as the current user narrowed
 * to read-only.
 */
abstract class AbstractYontrackTool(
    override val name: String,
    override val description: String,
    schema: String,
) : AITool {
    override val inputSchema: JsonNode = schema.parseAsJson()
}

/**
 * JSON schema of an object, from the JSON of its properties and its required ones
 */
internal fun objectSchema(properties: String, vararg required: String): String = """
    {
        "type": "object",
        "properties": { $properties },
        "required": [${required.joinToString(", ") { "\"$it\"" }}],
        "additionalProperties": false
    }
""".trimIndent()

internal fun stringProperty(name: String, description: String) =
    """"$name": {"type": "string", "description": "$description"}"""

internal fun intProperty(name: String, description: String, default: Int, minimum: Int? = null) =
    """"$name": {"type": "integer", ${minimum?.let { "\"minimum\": $it, " } ?: ""}"default": $default, "description": "$description"}"""

@Component
class ListProjectsYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "list_projects",
    description = "List all projects in Yontrack, optionally filtered by name",
    schema = objectSchema(stringProperty("name", "Filter by exact project name")),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.query(
            """
                query ListProjects(${'$'}name: String) {
                    projects(name: ${'$'}name) { id name description disabled }
                }
            """,
            mapOf("name" to input.optionalText("name")),
        ).path("projects").arrayOrEmpty()
}

@Component
class ListBranchesYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "list_branches",
    description = "List branches for a project, optionally filtered by name",
    schema = objectSchema(
        stringProperty("project", "Project name") + ", " + stringProperty("name", "Filter by branch name"),
        "project",
    ),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.query(
            """
                query ListBranches(${'$'}project: String!, ${'$'}name: String) {
                    branches(project: ${'$'}project, name: ${'$'}name) {
                        id name displayName description disabled project { id name }
                    }
                }
            """,
            mapOf("project" to input.optionalText("project"), "name" to input.optionalText("name")),
        ).path("branches").arrayOrEmpty()
}

private val BRANCH_ARGS = stringProperty("project", "Project name") + ", " + stringProperty("branch", "Branch name")

@Component
class ListBuildsYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "list_builds",
    description = "List builds for a branch",
    schema = objectSchema(
        BRANCH_ARGS + ", " + intProperty("count", "Max number of builds to return", 10),
        "project", "branch",
    ),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.query(
            """
                query ListBuilds(${'$'}project: String!, ${'$'}branch: String!, ${'$'}count: Int) {
                    branches(project: ${'$'}project, name: ${'$'}branch) {
                        builds(count: ${'$'}count) { id name displayName description creation { user time } }
                    }
                }
            """,
            mapOf(
                "project" to input.optionalText("project"),
                "branch" to input.optionalText("branch"),
                "count" to input.optionalInt("count", 10),
            ),
        ).path("branches").first().path("builds").arrayOrEmpty()
}

@Component
class FindBuildYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "find_build",
    description = "Find a specific build by project, branch, and build name",
    schema = objectSchema(BRANCH_ARGS + ", " + stringProperty("name", "Build name"), "project", "branch", "name"),
) {
    override fun execute(input: JsonNode): JsonNode {
        val builds = support.query(
            """
                query FindBuild(${'$'}project: String!, ${'$'}branch: String!, ${'$'}name: String!) {
                    builds(project: ${'$'}project, branch: ${'$'}branch, name: ${'$'}name) {
                        id name displayName description
                        branch { id name displayName project { id name } }
                        creation { user time }
                        runInfo { sourceType sourceUri triggerType triggerData runTime }
                    }
                }
            """,
            mapOf(
                "project" to input.optionalText("project"),
                "branch" to input.optionalText("branch"),
                "name" to input.optionalText("name"),
            ),
        ).path("builds")
        return builds.first().takeIf { !it.isMissingNode } ?: NullNode.instance
    }
}

@Component
class GetBuildDurationYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "get_build_duration",
    description = "Get the duration of a build, measured from build creation to its first promotion to a given level (defaults to BRONZE)",
    schema = objectSchema(
        BRANCH_ARGS + ", " + stringProperty("build", "Build name") + ", " +
                """"promotion": {"type": "string", "default": "BRONZE", "description": "Promotion level name to measure duration against"}""",
        "project", "branch", "build",
    ),
) {
    override fun execute(input: JsonNode): JsonNode {
        val project = input.optionalText("project")
        val branch = input.optionalText("branch")
        val build = input.optionalText("build")
        val promotion = input.optionalText("promotion") ?: "BRONZE"
        val buildData = support.query(
            """
                query GetBuildDuration(${'$'}project: String!, ${'$'}branch: String!, ${'$'}name: String!, ${'$'}promotion: String!) {
                    builds(project: ${'$'}project, branch: ${'$'}branch, name: ${'$'}name) {
                        creation { time }
                        promotionRuns(promotion: ${'$'}promotion) { creation { time } }
                    }
                }
            """,
            mapOf("project" to project, "branch" to branch, "name" to build, "promotion" to promotion),
        ).path("builds").first()
        if (buildData.isMissingNode) {
            throw AIToolException("Build not found: $build")
        }
        val buildCreatedAt = buildData.path("creation").path("time").asString()
        val promotionRun = buildData.path("promotionRuns").first()
        return if (promotionRun.isMissingNode) {
            linkedMapOf(
                "project" to project, "branch" to branch, "build" to build, "promotion" to promotion,
                "buildCreatedAt" to buildCreatedAt,
                "promoted" to false,
                "durationSeconds" to null,
            ).asJson()
        } else {
            val promotedAt = promotionRun.path("creation").path("time").asString()
            linkedMapOf(
                "project" to project, "branch" to branch, "build" to build, "promotion" to promotion,
                "buildCreatedAt" to buildCreatedAt,
                "promotedAt" to promotedAt,
                "durationSeconds" to Duration.between(parseTime(buildCreatedAt), parseTime(promotedAt))
                    .toMillis().let { Math.round(it / 1000.0) },
            ).asJson()
        }
    }

    /**
     * A time as GraphQL gives it: with an offset, or as a local UTC time
     */
    private fun parseTime(time: String): OffsetDateTime =
        try {
            OffsetDateTime.parse(time)
        } catch (_: Exception) {
            LocalDateTime.parse(time.removeSuffix("Z")).atOffset(java.time.ZoneOffset.UTC)
        }
}

@Component
class ListValidationStampsYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "list_validation_stamps",
    description = "List validation stamps for a branch",
    schema = objectSchema(BRANCH_ARGS + ", " + stringProperty("name", "Filter by stamp name"), "project", "branch"),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.query(
            """
                query ListValidationStamps(${'$'}project: String!, ${'$'}branch: String!, ${'$'}name: String) {
                    branches(project: ${'$'}project, name: ${'$'}branch) {
                        validationStamps(name: ${'$'}name) { id name description }
                    }
                }
            """,
            mapOf(
                "project" to input.optionalText("project"),
                "branch" to input.optionalText("branch"),
                "name" to input.optionalText("name"),
            ),
        ).path("branches").first().path("validationStamps").arrayOrEmpty()
}

private val BUILD_ARGS = BRANCH_ARGS + ", " + stringProperty("build", "Build name")

@Component
class GetValidationRunsYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "get_validation_runs",
    description = "Get validation runs for a build, optionally filtered by validation stamp",
    schema = objectSchema(
        BUILD_ARGS + ", " + stringProperty("validationStamp", "Filter by validation stamp name") + ", " +
                intProperty("count", "Max number of runs to return", 10),
        "project", "branch", "build",
    ),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.query(
            """
                query GetValidationRuns(${'$'}project: String!, ${'$'}branch: String!, ${'$'}build: String!, ${'$'}validationStamp: String, ${'$'}count: Int) {
                    builds(project: ${'$'}project, branch: ${'$'}branch, name: ${'$'}build) {
                        validationRuns(validationStamp: ${'$'}validationStamp, count: ${'$'}count) {
                            id runOrder description
                            lastStatus { statusID { id name } description }
                            creation { user time }
                            validationStamp { id name }
                        }
                    }
                }
            """,
            mapOf(
                "project" to input.optionalText("project"),
                "branch" to input.optionalText("branch"),
                "build" to input.optionalText("build"),
                "validationStamp" to input.optionalText("validationStamp"),
                "count" to input.optionalInt("count", 10),
            ),
        ).path("builds").first().path("validationRuns").arrayOrEmpty()
}

@Component
class ListPromotionLevelsYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "list_promotion_levels",
    description = "List all promotion levels for a branch",
    schema = objectSchema(BRANCH_ARGS, "project", "branch"),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.query(
            """
                query ListPromotionLevels(${'$'}project: String!, ${'$'}branch: String!) {
                    branches(project: ${'$'}project, name: ${'$'}branch) {
                        promotionLevels { id name description image }
                    }
                }
            """,
            mapOf("project" to input.optionalText("project"), "branch" to input.optionalText("branch")),
        ).path("branches").first().path("promotionLevels").arrayOrEmpty()
}

/**
 * The image of a promotion level, as an [image result][AIToolImage]: the MCP server returns it as an
 * image content, as the sidecar does.
 */
@Component
class GetPromotionLevelImageYontrackTool(
    private val structureService: StructureService,
) : AbstractYontrackTool(
    name = "get_promotion_level_image",
    description = "Fetch the PNG image for a promotion level. Returns an image if the promotion level has one, or an error text if it does not.",
    schema = objectSchema(
        """"promotionLevelId": {"type": "integer", "description": "Numeric ID of the promotion level"}""",
        "promotionLevelId",
    ),
) {
    override fun execute(input: JsonNode): JsonNode {
        val id = input.path("promotionLevelId").asInt()
        // Not found, not visible, or without an image: the same answer
        val document = structureService.findPromotionLevelByID(ID.of(id))
            ?.let { structureService.getPromotionLevelImage(it.id) }
            ?.takeIf { !it.isEmpty }
            ?: throw AIToolException("No image available for promotion level $id")
        return AIToolImage.toJson(document.type, document.content)
    }
}

@Component
class GetPromotionRunsYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "get_promotion_runs",
    description = "Get promotion runs for a build, optionally filtered by promotion level",
    schema = objectSchema(
        BUILD_ARGS + ", " + stringProperty("promotion", "Filter by promotion level name"),
        "project", "branch", "build",
    ),
) {
    override fun execute(input: JsonNode): JsonNode =
        support.query(
            """
                query GetPromotionRuns(${'$'}project: String!, ${'$'}branch: String!, ${'$'}build: String!, ${'$'}promotion: String) {
                    builds(project: ${'$'}project, branch: ${'$'}branch, name: ${'$'}build) {
                        promotionRuns(promotion: ${'$'}promotion) {
                            id description creation { user time } promotionLevel { id name }
                        }
                    }
                }
            """,
            mapOf(
                "project" to input.optionalText("project"),
                "branch" to input.optionalText("branch"),
                "build" to input.optionalText("build"),
                "promotion" to input.optionalText("promotion"),
            ),
        ).path("builds").first().path("promotionRuns").arrayOrEmpty()
}

@Component
class GetBuildLinksYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "get_build_links",
    description = "Get dependency links for a build (builds it uses and builds that use it)",
    schema = objectSchema(BUILD_ARGS, "project", "branch", "build"),
) {
    override fun execute(input: JsonNode): JsonNode {
        val build = support.query(
            """
                query GetBuildLinks(${'$'}project: String!, ${'$'}branch: String!, ${'$'}build: String!) {
                    builds(project: ${'$'}project, branch: ${'$'}branch, name: ${'$'}build) {
                        usingQualified {
                            pageItems { qualifier build { id name branch { id name project { id name } } } }
                            pageInfo { totalSize }
                        }
                        usedByQualified {
                            pageItems { qualifier build { id name branch { id name project { id name } } } }
                            pageInfo { totalSize }
                        }
                    }
                }
            """,
            mapOf(
                "project" to input.optionalText("project"),
                "branch" to input.optionalText("branch"),
                "build" to input.optionalText("build"),
            ),
        ).path("builds").first()
        return build.takeIf { !it.isMissingNode }
            ?: mapOf("usingQualified" to null, "usedByQualified" to null).asJson()
    }
}

/**
 * An image returned by a tool: `{"type": "image", "mimeType": ..., "data": <base64>}`. The MCP
 * server turns it into an image content; a model of the assistant would read it as JSON.
 */
object AIToolImage {

    /**
     * An image as the result of a tool
     */
    fun toJson(mimeType: String, content: ByteArray): JsonNode = mapOf(
        "type" to "image",
        "mimeType" to mimeType,
        "data" to Base64.getEncoder().encodeToString(content),
    ).asJson()

    /**
     * The image of a result, as its MIME type and its base64 data, or null when it is not one
     */
    fun fromJson(result: JsonNode): Pair<String, String>? =
        if (result.isObject && result.path("type").asString("") == "image" &&
            result.path("mimeType").isString && result.path("data").isString && result.size() == 3
        ) {
            result.path("mimeType").asString() to result.path("data").asString()
        } else {
            null
        }
}
