package net.nemerosa.ontrack.extension.ai.tool.yontrack

import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.arrayOrEmpty
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.first
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.optionalInt
import net.nemerosa.ontrack.extension.ai.tool.yontrack.YontrackToolSupport.Companion.optionalText
import net.nemerosa.ontrack.json.asJson
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import tools.jackson.databind.node.ObjectNode

/**
 * The agent-context tools of the `yontrack-mcp` sidecar: read-only answers composed from the
 * Yontrack 6 GraphQL API, with the same names, inputs and outputs (#2303).
 */

private val BUILD_ARGS = stringProperty("project", "Project name") + ", " +
        stringProperty("branch", "Branch name") + ", " +
        stringProperty("build", "Build name")

private val TARGET_ARGS = stringProperty(
    "promotionLevel",
    "Promotion level name on the build's branch. Exactly one of promotionLevel or environment."
) + ", " + stringProperty(
    "environment",
    "Environment name, targeting the project's slot in it. Exactly one of promotionLevel or environment."
) + ", " + stringProperty(
    "qualifier",
    "Slot qualifier, with environment only (defaults to the default slot)"
)

/**
 * A target: exactly one of a promotion level (on the build's branch) or a slot (environment and
 * qualifier).
 */
private sealed interface TargetInput {
    data class PromotionLevel(val name: String) : TargetInput
    data class Slot(val environment: String, val qualifier: String?) : TargetInput
}

/**
 * A resolved target
 */
private sealed interface ResolvedTarget {
    val kind: String
    val name: String
    val link: String

    data class PromotionLevel(override val name: String, override val link: String) : ResolvedTarget {
        override val kind = "promotionLevel"
    }

    data class Slot(
        val id: String,
        override val name: String,
        override val link: String,
        val slot: JsonNode,
    ) : ResolvedTarget {
        override val kind = "slot"
    }
}

/**
 * Reads the exactly-one-of target from the input
 *
 * @throws AIToolException When the input does not give exactly one target
 */
private fun targetOf(input: JsonNode): TargetInput {
    val promotionLevel = input.optionalText("promotionLevel")
    val environment = input.optionalText("environment")
    val qualifier = input.optionalText("qualifier")
    if ((promotionLevel != null) == (environment != null)) {
        throw AIToolException("Exactly one of 'promotionLevel' or 'environment' must be given")
    }
    if (environment == null && qualifier != null) {
        throw AIToolException("'qualifier' can only be used together with 'environment'")
    }
    return if (promotionLevel != null) {
        TargetInput.PromotionLevel(promotionLevel)
    } else {
        TargetInput.Slot(environment!!, qualifier)
    }
}

/**
 * Display name of a slot: `environment` or `environment/qualifier`
 */
private fun slotName(slot: JsonNode): String {
    val qualifier = slot.path("qualifier").asString("")
    val environment = slot.path("environment").path("name").asString()
    return if (qualifier.isNotEmpty()) "$environment/$qualifier" else environment
}

/**
 * Resolves a build by its names, and its target.
 *
 * @return The build (`id`, `name`, `displayName`) and its target
 * @throws AIToolException Naming the missing entity
 */
private fun YontrackToolSupport.resolveBuild(
    project: String,
    branch: String,
    build: String,
    target: TargetInput,
): Pair<JsonNode, ResolvedTarget> {
    val withLevels = target is TargetInput.PromotionLevel
    val withSlot = target is TargetInput.Slot
    val found = query(
        """
            query ResolveBuild(
                ${'$'}project: String!, ${'$'}branch: String!, ${'$'}build: String!,
                ${'$'}withLevels: Boolean!, ${'$'}withSlot: Boolean!, ${'$'}environment: String, ${'$'}qualifier: String
            ) {
                builds(project: ${'$'}project, branch: ${'$'}branch, name: ${'$'}build) {
                    id
                    name
                    displayName
                    branch @include(if: ${'$'}withLevels) { promotionLevels { id name } }
                    slots(environment: ${'$'}environment, qualifier: ${'$'}qualifier) @include(if: ${'$'}withSlot) {
                        id
                        qualifier
                        environment { name }
                        lastDeployedPipeline { id number build { id name displayName } }
                    }
                }
            }
        """,
        mapOf(
            "project" to project,
            "branch" to branch,
            "build" to build,
            "withLevels" to withLevels,
            "withSlot" to withSlot,
            "environment" to (target as? TargetInput.Slot)?.environment,
            "qualifier" to (target as? TargetInput.Slot)?.let { it.qualifier ?: "" },
        ),
    ).path("builds").first()
    if (found.isMissingNode) {
        throw AIToolException("Build '$build' not found on branch '$branch' of project '$project'")
    }
    val buildRef = JsonNodeFactory.instance.objectNode()
        .put("id", found.path("id").asString())
        .put("name", found.path("name").asString())
        .put("displayName", found.path("displayName").asString())
    return when (target) {
        is TargetInput.PromotionLevel -> {
            val level = found.path("branch").path("promotionLevels").values()
                .firstOrNull { it.path("name").asString() == target.name }
                ?: throw AIToolException("Promotion level '${target.name}' not found on branch '$branch' of project '$project'")
            buildRef to ResolvedTarget.PromotionLevel(
                name = level.path("name").asString(),
                link = uiLink("promotionLevel/${level.path("id").asString()}"),
            )
        }

        is TargetInput.Slot -> {
            val slot = found.path("slots").first()
            if (slot.isMissingNode) {
                val qualifier = target.qualifier?.takeIf { it.isNotEmpty() }?.let { " with qualifier '$it'" } ?: ""
                throw AIToolException("No slot for project '$project' in environment '${target.environment}'$qualifier")
            }
            val id = slot.path("id").asString()
            buildRef to ResolvedTarget.Slot(id = id, name = slotName(slot), link = slotLink(id), slot = slot)
        }
    }
}

private fun ResolvedTarget.toJson(): JsonNode =
    mapOf("kind" to kind, "name" to name, "link" to link).asJson()

@Component
class BuildReadinessYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "build_readiness",
    description = "Is a build ready for a promotion level or a deployment slot, and what is missing? Lists every missing item (validation, promotion, check, admission rule, manual approval, agent policy). Read-only: promotes or deploys nothing.",
    schema = objectSchema("$BUILD_ARGS, $TARGET_ARGS", "project", "branch", "build"),
) {
    override fun execute(input: JsonNode): JsonNode {
        val target = targetOf(input)
        val project = input.path("project").asString()
        val branch = input.path("branch").asString()
        val buildName = input.path("build").asString()
        val (build, resolved) = support.resolveBuild(project, branch, buildName, target)
        val readiness = support.query(
            """
                query BuildReadiness(${'$'}id: Int!, ${'$'}promotionLevel: String, ${'$'}slotId: String) {
                    builds(id: ${'$'}id) {
                        readiness(promotionLevel: ${'$'}promotionLevel, slotId: ${'$'}slotId) {
                            ready
                            missing { kind name message }
                        }
                    }
                }
            """,
            mapOf(
                "id" to build.path("id").asString().toInt(),
                "promotionLevel" to (resolved as? ResolvedTarget.PromotionLevel)?.name,
                "slotId" to (resolved as? ResolvedTarget.Slot)?.id,
            ),
        ).path("builds").first().path("readiness")
        if (readiness.isMissingNode || readiness.isNull) {
            throw AIToolException("Build '$buildName' not found on branch '$branch' of project '$project'")
        }
        return mapOf(
            "build" to support.compactBuild(build),
            "target" to resolved.toJson(),
            "ready" to readiness.path("ready").asBoolean(),
            "missing" to readiness.path("missing").values().map {
                mapOf(
                    "kind" to it.path("kind").asString(),
                    "name" to it.path("name").asString(),
                    "message" to it.path("message").asString(),
                )
            },
        ).asJson()
    }
}

@Component
class ChangesSinceDeployedYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "changes_since_deployed",
    description = "What changed between what is deployed in a slot (or the newest build of the same branch promoted to a level) and a candidate build? Returns the commits (with the assistants which helped write them), the issues and the dependency changes.",
    schema = objectSchema(
        "$BUILD_ARGS, $TARGET_ARGS, " + intProperty("maxCommits", "Maximum number of commits to return", 50, minimum = 1),
        "project", "branch", "build",
    ),
) {
    override fun execute(input: JsonNode): JsonNode {
        val target = targetOf(input)
        val project = input.path("project").asString()
        val branch = input.path("branch").asString()
        val maxCommits = input.optionalInt("maxCommits", 50)
        val (candidate, resolved) = support.resolveBuild(project, branch, input.path("build").asString(), target)

        var baselineBuild: JsonNode? = null
        var pipeline: Map<String, Any?>? = null
        when (resolved) {
            is ResolvedTarget.Slot -> {
                val deployed = resolved.slot.path("lastDeployedPipeline")
                if (deployed.isObject) {
                    baselineBuild = deployed.path("build")
                    pipeline = mapOf(
                        "number" to deployed.path("number").takeIf { it.isNumber }?.asInt(),
                        "link" to support.pipelineLink(deployed.path("id").asString()),
                    )
                }
            }

            is ResolvedTarget.PromotionLevel -> {
                baselineBuild = support.query(
                    """
                        query LastBuildAtLevel(${'$'}project: String!, ${'$'}branch: String!, ${'$'}promotionLevel: String!) {
                            builds(project: ${'$'}project, branch: ${'$'}branch, buildBranchFilter: { withPromotionLevel: ${'$'}promotionLevel, count: 1 }) {
                                id name displayName
                            }
                        }
                    """,
                    mapOf("project" to project, "branch" to branch, "promotionLevel" to resolved.name),
                ).path("builds").first().takeIf { !it.isMissingNode }
            }
        }

        val result = JsonNodeFactory.instance.objectNode()
        if (baselineBuild == null) {
            result.putNull("baseline")
            result.put(
                "reason",
                if (resolved is ResolvedTarget.Slot) "Nothing has been deployed yet in ${resolved.name}"
                else "No build of branch '$branch' has been promoted to ${resolved.name} yet",
            )
            result.set("candidate", support.compactBuild(candidate))
            return result
        }

        val baseline: ObjectNode = support.compactBuild(baselineBuild).apply {
            put("via", resolved.kind)
            put("target", resolved.name)
            pipeline?.let { set("pipeline", it.asJson()) }
        }
        result.set("baseline", baseline)
        result.set("candidate", support.compactBuild(candidate))

        fun empty(reason: String? = null): JsonNode = result.apply {
            putArray("commits")
            putArray("issues")
            putArray("linkChanges")
            put("truncated", false)
            put("totalCommits", 0)
            reason?.let { put("reason", it) }
        }

        if (baselineBuild.path("id").asString() == candidate.path("id").asString()) {
            return empty()
        }

        val changeLog = support.query(
            """
                query ChangeLog(${'$'}from: Int!, ${'$'}to: Int!) {
                    scmChangeLog(from: ${'$'}from, to: ${'$'}to) {
                        commits {
                            commit {
                                shortId message author timestamp link
                                assistants { name markers sessionLink }
                            }
                        }
                        issues { issues { displayKey summary status { name } url } }
                        linkChanges {
                            project { name }
                            qualifier
                            from { name displayName }
                            to { name displayName }
                        }
                    }
                }
            """,
            mapOf(
                "from" to baselineBuild.path("id").asString().toInt(),
                "to" to candidate.path("id").asString().toInt(),
            ),
        ).path("scmChangeLog")
        if (!changeLog.isObject) {
            return empty("No SCM change log is available for this project")
        }

        val commits = changeLog.path("commits").values().map { it.path("commit") }.map { commit ->
            mapOf(
                "shortId" to commit.path("shortId").asString(),
                "message" to commit.path("message").asString("").lines().first(),
                "author" to commit.path("author").asString(),
                "timestamp" to commit.path("timestamp").asString(),
                "link" to commit.path("link").asString(),
                "assistants" to commit.path("assistants"),
            )
        }
        result.set("commits", commits.take(maxCommits).asJson())
        result.set("issues", changeLog.path("issues").path("issues").values().map { issue ->
            mapOf(
                "displayKey" to issue.path("displayKey").textOrNull(),
                "summary" to issue.path("summary").textOrNull(),
                "status" to issue.path("status").path("name").textOrNull(),
                "url" to issue.path("url").textOrNull(),
            )
        }.asJson())
        result.set("linkChanges", changeLog.path("linkChanges").values().map { change ->
            mapOf(
                "project" to change.path("project").path("name").asString(),
                "qualifier" to change.path("qualifier").asString(),
                "from" to change.path("from").path("displayName").textOrNull(),
                "to" to change.path("to").path("displayName").textOrNull(),
            )
        }.asJson())
        result.put("truncated", commits.size > maxCommits)
        result.put("totalCommits", commits.size)
        return result
    }
}

private fun JsonNode.textOrNull(): String? = takeIf { it.isString }?.asString()

@Component
class DeploymentsYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "deployments",
    description = "What is deployed where for a project? For each environment (in order) and each slot of the project: the last deployed build, and the pipeline in progress when there is one.",
    schema = objectSchema(
        stringProperty("project", "Project name") + ", " + stringProperty("environment", "Only this environment"),
        "project",
    ),
) {
    override fun execute(input: JsonNode): JsonNode {
        val project = input.path("project").asString()
        val environment = input.optionalText("environment")
        val environments = support.query(
            """
                query Deployments(${'$'}project: String!) {
                    environments(filter: { projects: [${'$'}project] }) {
                        name
                        order
                        slots(projects: [${'$'}project]) {
                            id
                            qualifier
                            lastDeployedPipeline { id number end build { id name displayName } }
                            currentPipeline { id number status build { id name displayName } }
                        }
                    }
                }
            """,
            mapOf("project" to project),
        ).path("environments").values()
            .filter { it.path("slots").size() > 0 }
            .filter { environment == null || it.path("name").asString() == environment }
            .sortedBy { it.path("order").takeIf { o -> o.isNumber }?.asLong() ?: Long.MAX_VALUE }
        if (environment != null && environments.isEmpty()) {
            throw AIToolException("No slot for project '$project' in environment '$environment'")
        }
        return mapOf(
            "project" to project,
            "environments" to environments.map { env ->
                mapOf(
                    "name" to env.path("name").asString(),
                    "order" to env.path("order").takeIf { it.isNumber }?.asInt(),
                    "slots" to env.path("slots").values().map { slot -> slot(slot) },
                )
            },
        ).asJson()
    }

    private fun slot(slot: JsonNode): JsonNode {
        val deployed = slot.path("lastDeployedPipeline").takeIf { it.isObject }
        val current = slot.path("currentPipeline").takeIf { it.isObject }
        val node = JsonNodeFactory.instance.objectNode()
            .put("qualifier", slot.path("qualifier").asString())
            .put("link", support.slotLink(slot.path("id").asString()))
        if (deployed != null) {
            node.set("deployed", support.compactBuild(deployed.path("build")).apply {
                set(
                    "pipeline", mapOf(
                        "number" to deployed.path("number").takeIf { it.isNumber }?.asInt(),
                        "finishedAt" to deployed.path("end").textOrNull(),
                        "link" to support.pipelineLink(deployed.path("id").asString()),
                    ).asJson()
                )
            })
        } else {
            node.putNull("deployed")
        }
        if (current != null && current.path("id").asString() != deployed?.path("id")?.asString()) {
            node.set("inProgress", support.compactBuild(current.path("build")).apply {
                put("status", current.path("status").asString())
                set(
                    "pipeline", mapOf(
                        "number" to current.path("number").takeIf { it.isNumber }?.asInt(),
                        "link" to support.pipelineLink(current.path("id").asString()),
                    ).asJson()
                )
            })
        }
        return node
    }
}

@Component
class DependencyBuildsAtLevelYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "dependency_builds_at_level",
    description = "Which builds of a (dependency) project are at a given promotion level? Newest first, on one branch or across the whole project.",
    schema = objectSchema(
        stringProperty("project", "Project name") + ", " +
                stringProperty("promotionLevel", "Promotion level name") + ", " +
                stringProperty("branch", "Only builds of this branch (whole project when omitted)") + ", " +
                intProperty("count", "Maximum number of builds to return", 10, minimum = 1),
        "project", "promotionLevel",
    ),
) {
    override fun execute(input: JsonNode): JsonNode {
        val project = input.path("project").asString()
        val promotionLevel = input.path("promotionLevel").asString()
        val branch = input.optionalText("branch")
        val count = input.optionalInt("count", 10)
        val fields = """
            id
            name
            displayName
            branch { name }
            creation { time }
            promotionRuns(promotion: ${'$'}promotionLevel) { creation { time } }
        """
        val builds = if (branch != null) {
            support.query(
                """
                    query BranchBuildsAtLevel(${'$'}project: String!, ${'$'}branch: String!, ${'$'}promotionLevel: String!, ${'$'}count: Int!) {
                        builds(project: ${'$'}project, branch: ${'$'}branch, buildBranchFilter: { withPromotionLevel: ${'$'}promotionLevel, count: ${'$'}count }) {
                            $fields
                        }
                    }
                """,
                mapOf("project" to project, "branch" to branch, "promotionLevel" to promotionLevel, "count" to count),
            )
        } else {
            // buildBranchFilter requires a branch: across the project, the build search form is used instead
            support.query(
                """
                    query ProjectBuildsAtLevel(${'$'}project: String!, ${'$'}promotionLevel: String!, ${'$'}count: Int!) {
                        builds(project: ${'$'}project, buildProjectFilter: { promotionName: ${'$'}promotionLevel, maximumCount: ${'$'}count }) {
                            $fields
                        }
                    }
                """,
                mapOf("project" to project, "promotionLevel" to promotionLevel, "count" to count),
            )
        }.path("builds").arrayOrEmpty().values()
            // the project search matches builds having "at least" the promotion: keep those promoted to the level itself
            .filter { it.path("promotionRuns").size() > 0 }
            .sortedByDescending { it.path("id").asString().toLong() }
            .map { build ->
                support.compactBuild(build).apply {
                    put("branch", build.path("branch").path("name").asString())
                    set("creationTime", build.path("creation").path("time").takeIf { it.isString } ?: nullNode())
                    // the latest promotion to the level, which may differ from the build creation order
                    val promotedAt = build.path("promotionRuns").values()
                        .mapNotNull { it.path("creation").path("time").textOrNull() }
                        .sorted()
                        .lastOrNull()
                    if (promotedAt != null) put("promotedAt", promotedAt) else putNull("promotedAt")
                }
            }
        return mapOf("project" to project, "promotionLevel" to promotionLevel, "builds" to builds).asJson()
    }
}

@Component
class AgentPolicyYontrackTool(
    private val support: YontrackToolSupport,
) : AbstractYontrackTool(
    name = "agent_policy",
    description = "What may the agent behind the current token do on a project? The owner of the agent, whether it can record evidence (builds, validations, links), the promotion levels it may promote to and the slots it may deploy to. Returns { agent: false } for a human token.",
    schema = objectSchema(
        stringProperty("project", "Project name") + ", " + stringProperty("branch", "Only the promotion levels of this branch"),
        "project",
    ),
) {
    override fun execute(input: JsonNode): JsonNode {
        val policy = support.query(
            """
                query AgentPolicy(${'$'}project: String!, ${'$'}branch: String) {
                    user {
                        agentPolicy(project: ${'$'}project) {
                            owner
                            canRecordEvidence
                            promotionLevels(branch: ${'$'}branch) { branch name }
                            slots { environment qualifier manualApproval }
                        }
                    }
                }
            """,
            mapOf("project" to input.path("project").asString(), "branch" to input.optionalText("branch")),
        ).path("user").path("agentPolicy")
        if (!policy.isObject) {
            return mapOf("agent" to false).asJson()
        }
        return mapOf(
            "agent" to true,
            "owner" to policy.path("owner").asString(),
            "canRecordEvidence" to policy.path("canRecordEvidence").asBoolean(),
            "promotionLevels" to policy.path("promotionLevels").values().map {
                mapOf("branch" to it.path("branch").asString(), "name" to it.path("name").asString())
            },
            "slots" to policy.path("slots").values().map {
                mapOf(
                    "environment" to it.path("environment").asString(),
                    "qualifier" to it.path("qualifier").asString(),
                    "manualApproval" to it.path("manualApproval").asBoolean(),
                )
            },
        ).asJson()
    }
}
