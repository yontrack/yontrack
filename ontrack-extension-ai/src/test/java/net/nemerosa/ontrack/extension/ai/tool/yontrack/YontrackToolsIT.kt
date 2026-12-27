package net.nemerosa.ontrack.extension.ai.tool.yontrack

import net.nemerosa.ontrack.common.Document
import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ValidationRunStatusID
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The Yontrack tools - the tool set of the `yontrack-mcp` sidecar (#2303) - called by their names,
 * as the MCP server calls them: as a user narrowed to read-only, the AI assistant being disabled
 * (the default). Their outputs have the shapes of the outputs of the sidecar.
 *
 * Not transactional: a tool runs on a thread of its own, and must find what the test created.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class YontrackToolsIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var toolExecutor: AIToolExecutor

    private fun call(name: String, vararg input: Pair<String, Any?>): AIToolOutcome =
        asAccountWithGlobalRole(Roles.GLOBAL_READ_ONLY) { securityService.asReadOnly { toolExecutor.call(name, mapOf(*input).asJson()) } }

    private fun success(name: String, vararg input: Pair<String, Any?>): JsonNode {
        val outcome = call(name, *input)
        assertIs<AIToolOutcome.Success>(outcome, "Tool `$name` succeeds: $outcome")
        return outcome.result
    }

    private fun failure(name: String, vararg input: Pair<String, Any?>): String {
        val outcome = call(name, *input)
        assertIs<AIToolOutcome.Failure>(outcome, "Tool `$name` fails: $outcome")
        return outcome.message
    }

    private fun JsonNode.keys(): List<String> = propertyNames().toList()


    // Structure

    @Test
    fun `list_projects - filtered by name`() {
        val project = asAdmin { project() }
        val projects = success("list_projects", "name" to project.name)
        assertEquals(1, projects.size())
        val item = projects.first()
        assertEquals(listOf("id", "name", "description", "disabled"), item.keys())
        assertEquals(project.id(), item.path("id").asInt())
        assertEquals(project.name, item.path("name").asString())
    }

    @Test
    fun `list_branches - with their project`() {
        val branch = asAdmin { project { branch() } }
        val branches = success("list_branches", "project" to branch.project.name)
        assertEquals(1, branches.size())
        val item = branches.first()
        assertEquals(listOf("id", "name", "displayName", "description", "disabled", "project"), item.keys())
        assertEquals(branch.project.name, item.path("project").path("name").asString())
    }

    @Test
    fun `list_builds, find_build and get_build_duration`() {
        lateinit var build: Build
        val branch = asAdmin {
            project {
                branch {
                    val bronze = promotionLevel("BRONZE")
                    build("1")
                    build = build("2") { promote(bronze) }
                }
            }.branches().first()
        }
        val builds = success("list_builds", "project" to branch.project.name, "branch" to branch.name, "count" to 1)
        assertEquals(1, builds.size())
        assertEquals(listOf("id", "name", "displayName", "description", "creation"), builds.first().keys())
        assertEquals("2", builds.first().path("name").asString())

        val found = success("find_build", "project" to branch.project.name, "branch" to branch.name, "name" to "2")
        assertEquals(build.id(), found.path("id").asInt())
        assertEquals(branch.project.name, found.path("branch").path("project").path("name").asString())
        assertTrue(found.has("runInfo"))

        val none = success("find_build", "project" to branch.project.name, "branch" to branch.name, "name" to "x")
        assertTrue(none.isNull, "No build: null")

        val duration = success("get_build_duration", "project" to branch.project.name, "branch" to branch.name, "build" to "2")
        assertEquals(
            listOf("project", "branch", "build", "promotion", "buildCreatedAt", "promotedAt", "durationSeconds"),
            duration.keys(),
        )
        assertEquals("BRONZE", duration.path("promotion").asString())
        assertTrue(duration.path("durationSeconds").isNumber)

        val notPromoted = success("get_build_duration", "project" to branch.project.name, "branch" to branch.name, "build" to "1")
        assertFalse(notPromoted.path("promoted").asBoolean())
        assertTrue(notPromoted.path("durationSeconds").isNull)

        assertEquals(
            "Build not found: x",
            failure("get_build_duration", "project" to branch.project.name, "branch" to branch.name, "build" to "x"),
        )
    }

    @Test
    fun `Validation stamps and runs, promotion levels and runs`() {
        lateinit var build: Build
        val branch = asAdmin {
            project {
                branch {
                    val vs = validationStamp("CI")
                    val pl = promotionLevel("GOLD")
                    build = build("1") {
                        validate(vs, ValidationRunStatusID.STATUS_FAILED)
                        promote(pl)
                    }
                }
            }.branches().first()
        }
        val args = arrayOf("project" to branch.project.name, "branch" to branch.name)

        val stamps = success("list_validation_stamps", *args)
        assertEquals(listOf("id", "name", "description"), stamps.single().keys())

        val runs = success("get_validation_runs", *args, "build" to build.name)
        val run = runs.single()
        assertEquals(listOf("id", "runOrder", "description", "lastStatus", "creation", "validationStamp"), run.keys())
        assertEquals("FAILED", run.path("lastStatus").path("statusID").path("id").asString())
        assertEquals("CI", run.path("validationStamp").path("name").asString())

        val levels = success("list_promotion_levels", *args)
        assertEquals(listOf("id", "name", "description", "image"), levels.single().keys())
        assertFalse(levels.single().path("image").asBoolean())

        val promotions = success("get_promotion_runs", *args, "build" to build.name)
        assertEquals(listOf("id", "description", "creation", "promotionLevel"), promotions.single().keys())
        assertEquals("GOLD", promotions.single().path("promotionLevel").path("name").asString())
    }

    @Test
    fun `get_promotion_level_image - an image, or an error without one`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val (with, without) = asAdmin {
            project {
                branch {
                    promotionLevel("WITH").apply { structureService.setPromotionLevelImage(id, Document("image/png", png)) }
                    promotionLevel("WITHOUT")
                }
            }.branches().first().let { branch ->
                structureService.getPromotionLevelListForBranch(branch.id).let { levels ->
                    levels.first { it.name == "WITH" } to levels.first { it.name == "WITHOUT" }
                }
            }
        }
        val image = success("get_promotion_level_image", "promotionLevelId" to with.id())
        assertEquals("image/png" to Base64.getEncoder().encodeToString(png), AIToolImage.fromJson(image))
        assertEquals(
            "No image available for promotion level ${without.id()}",
            failure("get_promotion_level_image", "promotionLevelId" to without.id()),
        )
    }

    @Test
    fun `get_build_links - both directions`() {
        lateinit var source: Build
        lateinit var target: Build
        asAdmin {
            target = project { branch { build("t") } }.branches().first().let { structureService.getLastBuild(it.id).get() }
            source = project { branch { build("s") } }.branches().first().let { structureService.getLastBuild(it.id).get() }
            source.linkTo(target, "q")
        }
        val links = success(
            "get_build_links",
            "project" to source.project.name, "branch" to source.branch.name, "build" to source.name,
        )
        assertEquals(listOf("usingQualified", "usedByQualified"), links.keys())
        val using = links.path("usingQualified")
        assertEquals(1, using.path("pageInfo").path("totalSize").asInt())
        assertEquals("q", using.path("pageItems").first().path("qualifier").asString())
        assertEquals(target.project.name, using.path("pageItems").first().path("build").path("branch").path("project").path("name").asString())
    }

    @Test
    fun `Invalid input is refused`() {
        assertTrue(failure("list_builds", "project" to "p").startsWith("Invalid input for the tool `list_builds`: "))
    }

    // Search

    @Test
    fun `search - the page shape of the sidecar`() {
        val result = success("search", "token" to uid("nothing"))
        assertEquals(listOf("pageItems", "pageInfo", "capped", "message"), result.keys())
        assertEquals(0, result.path("pageInfo").path("totalSize").asInt())
        assertEquals(0, result.path("pageItems").size())
        assertEquals(
            listOf("pageItems", "pageInfo", "capped", "message"),
            success("search_commits", "token" to uid("nothing")).keys(),
        )
        assertEquals(
            listOf("pageItems", "pageInfo", "capped", "message"),
            success("search_issues", "token" to uid("nothing")).keys(),
        )
    }

    // GraphQL

    @Test
    fun `graphql_query - returns the data`() {
        val project = asAdmin { project() }
        val data = success(
            "graphql_query",
            "query" to "query P(\$name: String) { projects(name: \$name) { name } }",
            "variables" to mapOf("name" to project.name),
        )
        assertEquals(project.name, data.path("projects").first().path("name").asString())
    }

    @Test
    fun `graphql_query - a mutation is refused, whatever precedes it`() {
        val project = asAdmin { project() }
        listOf(
            """mutation { disableProject(input: {id: ${project.id()}}) { errors { message } } }""",
            "   # A comment\n  mutation { disableProject(input: {id: ${project.id()}}) { errors { message } } }",
        ).forEach { query ->
            failure("graphql_query", "query" to query)
            assertFalse(asAdmin { structureService.getProject(project.id).isDisabled }, "Not disabled by: $query")
        }
    }

    // Agent context - the tools reading the slots and the change log: `YontrackAgentContextToolsIT`

    @Test
    fun `dependency_builds_at_level - newest first`() {
        val branch = asAdmin {
            project {
                branch {
                    val pl = promotionLevel("GOLD")
                    build("1") { promote(pl) }
                    build("2")
                    build("3") { promote(pl) }
                }
            }.branches().first()
        }
        listOf(
            success("dependency_builds_at_level", "project" to branch.project.name, "promotionLevel" to "GOLD", "branch" to branch.name),
            success("dependency_builds_at_level", "project" to branch.project.name, "promotionLevel" to "GOLD"),
        ).forEach { result ->
            assertEquals(listOf("project", "promotionLevel", "builds"), result.keys())
            assertEquals(listOf("3", "1"), result.path("builds").values().map { it.path("name").asString() })
            val first = result.path("builds").first()
            assertEquals(listOf("name", "displayName", "link", "branch", "creationTime", "promotedAt"), first.keys())
        }
    }

    @Test
    fun `agent_policy - a human`() {
        val project = asAdmin { project() }
        assertEquals(mapOf("agent" to false).asJson(), success("agent_policy", "project" to project.name))
    }

    private fun net.nemerosa.ontrack.model.structure.Project.branches() =
        structureService.getBranchesForProject(id)
}
