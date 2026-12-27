package net.nemerosa.ontrack.extension.ai.tool.yontrack

import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.extension.ai.tool.AIWriteTool
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.first
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.optionalText
import net.nemerosa.ontrack.json.parseAsJson
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.StringNode

/**
 * The mutation tools of the `yontrack-mcp` sidecar, with the same names, inputs and outputs (#2304).
 *
 * Each runs the mutation of the sidecar, in-process, as the current user **not** narrowed to
 * read-only - only ever through the agent-action service, which records it. The permissions and, for
 * an agent, the agent policy (a promotion only on a level admitting agents) apply as for the GraphQL
 * API. A user error of the payload fails the call with its message, as in the sidecar.
 */
abstract class AbstractYontrackWriteTool(
    override val name: String,
    override val description: String,
    schema: String,
    override val destructive: Boolean = false,
) : AIWriteTool {

    override val inputSchema: JsonNode = schema.parseAsJson()

    override fun project(input: JsonNode): String? = input.optionalText("project")

    protected fun JsonNode.text(name: String): String = optionalText(name) ?: ""
}

private val PROJECT_ARG = stringProperty("project", "Project name")
private val BRANCH_ARGS = PROJECT_ARG + ", " + stringProperty("branch", "Branch name")
private val BUILD_ARGS = BRANCH_ARGS + ", " + stringProperty("build", "Build name")

/**
 * ID of a branch, by its project and name, as the sidecar resolves it
 */
private fun YontrackToolSupport.branchId(project: String, branch: String): Int {
    val node = query(
        """
            query ResolveBranch(${'$'}project: String!, ${'$'}branch: String!) {
                branches(project: ${'$'}project, name: ${'$'}branch) { id }
            }
        """,
        mapOf("project" to project, "branch" to branch),
    ).path("branches").first()
    if (node.isMissingNode) {
        throw AIToolException("Branch not found: $project/$branch")
    }
    return node.path("id").asInt()
}

@Component
class CreateProjectYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackWriteTool(
    name = "create_project",
    description = "Create a new project in Yontrack",
    schema = objectSchema(
        stringProperty("name", "Project name") + ", " + stringProperty("description", "Project description"),
        "name",
    ),
) {
    override fun project(input: JsonNode): String? = null

    override fun summarize(input: JsonNode): String = "Create the project ${input.text("name")}"

    override fun execute(input: JsonNode): JsonNode =
        support.mutate(
            """
                mutation CreateProject(${'$'}name: String!, ${'$'}description: String) {
                    createProject(input: { name: ${'$'}name, description: ${'$'}description }) {
                        project { id name description disabled }
                        errors { message }
                    }
                }
            """,
            mapOf("name" to input.text("name"), "description" to input.optionalText("description")),
            "createProject",
        ).path("project")
}

@Component
class CreateBranchYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackWriteTool(
    name = "create_branch",
    description = "Create a new branch in a project",
    schema = objectSchema(
        PROJECT_ARG + ", " + stringProperty("name", "Branch name") + ", " +
                stringProperty("description", "Branch description"),
        "project", "name",
    ),
) {
    override fun summarize(input: JsonNode): String =
        "Create the branch ${input.text("name")} in the project ${input.text("project")}"

    override fun execute(input: JsonNode): JsonNode =
        support.mutate(
            """
                mutation CreateBranch(${'$'}projectName: String!, ${'$'}name: String!, ${'$'}description: String) {
                    createBranch(input: { projectName: ${'$'}projectName, name: ${'$'}name, description: ${'$'}description }) {
                        branch { id name displayName description disabled project { id name } }
                        errors { message }
                    }
                }
            """,
            mapOf(
                "projectName" to input.text("project"),
                "name" to input.text("name"),
                "description" to input.optionalText("description"),
            ),
            "createBranch",
        ).path("branch")
}

@Component
class CreateBuildYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackWriteTool(
    name = "create_build",
    description = "Create a new build on a branch",
    schema = objectSchema(
        BRANCH_ARGS + ", " + stringProperty("name", "Build name (e.g. '1.0.42')") + ", " +
                stringProperty("description", "Build description"),
        "project", "branch", "name",
    ),
) {
    override fun summarize(input: JsonNode): String =
        "Create the build ${input.text("name")} on the branch ${input.text("branch")} of ${input.text("project")}"

    override fun execute(input: JsonNode): JsonNode =
        support.mutate(
            """
                mutation CreateBuild(${'$'}project: String!, ${'$'}branch: String!, ${'$'}name: String!, ${'$'}description: String) {
                    createBuild(input: { projectName: ${'$'}project, branchName: ${'$'}branch, name: ${'$'}name, description: ${'$'}description }) {
                        build { id name displayName description branch { id name displayName project { id name } } }
                        errors { message }
                    }
                }
            """,
            mapOf(
                "project" to input.text("project"),
                "branch" to input.text("branch"),
                "name" to input.text("name"),
                "description" to input.optionalText("description"),
            ),
            "createBuild",
        ).path("build")
}

@Component
class CreateValidationStampYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackWriteTool(
    name = "create_validation_stamp",
    description = "Create a new validation stamp on a branch",
    schema = objectSchema(
        BRANCH_ARGS + ", " + stringProperty("name", "Validation stamp name") + ", " +
                """"description": {"type": "string", "default": "", "description": "Description"}""",
        "project", "branch", "name",
    ),
) {
    override fun summarize(input: JsonNode): String =
        "Create the validation stamp ${input.text("name")} on the branch ${input.text("branch")} of ${input.text("project")}"

    override fun execute(input: JsonNode): JsonNode {
        val branchId = support.branchId(input.text("project"), input.text("branch"))
        return support.mutate(
            """
                mutation CreateValidationStampById(${'$'}branchId: Int!, ${'$'}name: String!, ${'$'}description: String!) {
                    createValidationStampById(input: { branchId: ${'$'}branchId, name: ${'$'}name, description: ${'$'}description }) {
                        validationStamp { id name description }
                        errors { message }
                    }
                }
            """,
            mapOf("branchId" to branchId, "name" to input.text("name"), "description" to input.text("description")),
            "createValidationStampById",
        ).path("validationStamp")
    }
}

@Component
class CreateValidationRunYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackWriteTool(
    name = "create_validation_run",
    description = "Create a validation run for a build with a status",
    schema = objectSchema(
        BUILD_ARGS + ", " + stringProperty("validationStamp", "Validation stamp name") + ", " +
                """"status": {"type": "string", "enum": ["PASSED", "FAILED", "WARNING", "DEFECTIVE", "INTERRUPTED", "INVESTIGATED"], "description": "Validation status"}""" +
                ", " + stringProperty("description", "Optional description or notes"),
        "project", "branch", "build", "validationStamp", "status",
    ),
) {
    override fun summarize(input: JsonNode): String =
        "Validate the build ${input.text("build")} of ${input.text("project")}/${input.text("branch")} " +
                "on ${input.text("validationStamp")} with the status ${input.text("status")}"

    override fun execute(input: JsonNode): JsonNode =
        support.mutate(
            """
                mutation CreateValidationRun(
                    ${'$'}project: String!, ${'$'}branch: String!, ${'$'}build: String!,
                    ${'$'}validationStamp: String!, ${'$'}status: String!, ${'$'}description: String
                ) {
                    createValidationRun(input: {
                        project: ${'$'}project, branch: ${'$'}branch, build: ${'$'}build,
                        validationStamp: ${'$'}validationStamp, validationRunStatus: ${'$'}status, description: ${'$'}description
                    }) {
                        validationRun { id runOrder lastStatus { statusID { id name } } }
                        errors { message }
                    }
                }
            """,
            mapOf(
                "project" to input.text("project"),
                "branch" to input.text("branch"),
                "build" to input.text("build"),
                "validationStamp" to input.text("validationStamp"),
                "status" to input.text("status"),
                "description" to input.optionalText("description"),
            ),
            "createValidationRun",
        ).path("validationRun")
}

@Component
class CreatePromotionLevelYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackWriteTool(
    name = "create_promotion_level",
    description = "Create a new promotion level on a branch",
    schema = objectSchema(
        BRANCH_ARGS + ", " + stringProperty("name", "Promotion level name (e.g. 'GOLD', 'SILVER')") + ", " +
                """"description": {"type": "string", "default": "", "description": "Description"}""",
        "project", "branch", "name",
    ),
) {
    override fun summarize(input: JsonNode): String =
        "Create the promotion level ${input.text("name")} on the branch ${input.text("branch")} of ${input.text("project")}"

    override fun execute(input: JsonNode): JsonNode {
        val branchId = support.branchId(input.text("project"), input.text("branch"))
        return support.mutate(
            """
                mutation CreatePromotionLevelById(${'$'}branchId: Int!, ${'$'}name: String!, ${'$'}description: String!) {
                    createPromotionLevelById(input: { branchId: ${'$'}branchId, name: ${'$'}name, description: ${'$'}description }) {
                        promotionLevel { id name description branch { id name } }
                        errors { message }
                    }
                }
            """,
            mapOf("branchId" to branchId, "name" to input.text("name"), "description" to input.text("description")),
            "createPromotionLevelById",
        ).path("promotionLevel")
    }
}

@Component
class PromoteBuildYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackWriteTool(
    name = "promote_build",
    description = "Promote a build to a promotion level",
    schema = objectSchema(
        BUILD_ARGS + ", " + stringProperty("promotion", "Promotion level name") + ", " +
                stringProperty("description", "Optional description"),
        "project", "branch", "build", "promotion",
    ),
) {
    override fun summarize(input: JsonNode): String =
        "Promote the build ${input.text("build")} of ${input.text("project")}/${input.text("branch")} to ${input.text("promotion")}"

    override fun execute(input: JsonNode): JsonNode =
        support.mutate(
            """
                mutation PromoteBuild(
                    ${'$'}project: String!, ${'$'}branch: String!, ${'$'}build: String!,
                    ${'$'}promotion: String!, ${'$'}description: String
                ) {
                    createPromotionRun(input: {
                        project: ${'$'}project, branch: ${'$'}branch, build: ${'$'}build,
                        promotion: ${'$'}promotion, description: ${'$'}description
                    }) {
                        promotionRun { id description creation { user time } promotionLevel { id name } }
                        errors { message }
                    }
                }
            """,
            mapOf(
                "project" to input.text("project"),
                "branch" to input.text("branch"),
                "build" to input.text("build"),
                "promotion" to input.text("promotion"),
                "description" to input.optionalText("description"),
            ),
            "createPromotionRun",
        ).path("promotionRun")
}

@Component
class SetBuildLinksYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackWriteTool(
    name = "set_build_links",
    description = "Set dependency links from a build to one or more target builds",
    schema = objectSchema(
        stringProperty("fromProject", "Source project name") + ", " +
                stringProperty("fromBuild", "Source build name") + ", " +
                """
                    "links": {
                        "type": "array",
                        "description": "Target builds to link to",
                        "items": {
                            "type": "object",
                            "properties": {
                                ${stringProperty("project", "Target project name")},
                                ${stringProperty("build", "Target build name")},
                                ${stringProperty("qualifier", "Optional link qualifier")}
                            },
                            "required": ["project", "build"],
                            "additionalProperties": false
                        }
                    }
                """.trimIndent(),
        "fromProject", "fromBuild", "links",
    ),
) {
    override fun project(input: JsonNode): String? = input.optionalText("fromProject")

    override fun summarize(input: JsonNode): String {
        val links = input.path("links").values().joinToString(", ") { link ->
            val qualifier = link.optionalText("qualifier")?.takeIf { it.isNotBlank() }?.let { " [$it]" } ?: ""
            "${link.text("project")}/${link.text("build")}$qualifier"
        }
        return "Link the build ${input.text("fromBuild")} of ${input.text("fromProject")} to $links"
    }

    override fun execute(input: JsonNode): JsonNode {
        support.mutate(
            """
                mutation LinksBuild(${'$'}fromProject: String!, ${'$'}fromBuild: String!, ${'$'}links: [LinksBuildInputItem!]!) {
                    linksBuild(input: { fromProject: ${'$'}fromProject, fromBuild: ${'$'}fromBuild, links: ${'$'}links }) {
                        errors { message }
                    }
                }
            """,
            mapOf(
                "fromProject" to input.text("fromProject"),
                "fromBuild" to input.text("fromBuild"),
                "links" to input.path("links").values().map { link ->
                    mapOf(
                        "project" to link.text("project"),
                        "build" to link.text("build"),
                        "qualifier" to link.optionalText("qualifier"),
                    ).filterValues { it != null }
                },
            ),
            "linksBuild",
        )
        // The text of the sidecar
        return StringNode.valueOf("Build links updated successfully.")
    }
}
