package net.nemerosa.ontrack.boot.mcp

import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.it.AbstractDSLTestSupport
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.security.Roles
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.boot.Application
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The agent-context tools of the MCP server (#2303), called by their names as the server calls them,
 * with every extension of the application: they read the slots of the environments and the SCM
 * change log, which the module of the tools does not ship.
 *
 * Not transactional: a tool runs on a thread of its own, and must find what the test created.
 */
@SpringBootTest(
    classes = [Application::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class YontrackAgentContextToolsIT : AbstractDSLTestSupport() {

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

    private val ui: String get() = ontrackConfigProperties.url.trimEnd('/')



    @Test
    fun `build_readiness - for a promotion level`() {
        lateinit var build: Build
        asAdmin {
            project {
                branch {
                    promotionLevel("SILVER")
                    build = build("1")
                }
            }
        }
        val result = success(
            "build_readiness",
            "project" to build.project.name, "branch" to build.branch.name, "build" to build.name,
            "promotionLevel" to "SILVER",
        )
        assertEquals(listOf("build", "target", "ready", "missing"), result.keys())
        assertEquals("$ui/build/${build.id()}", result.path("build").path("link").asString())
        assertEquals("promotionLevel", result.path("target").path("kind").asString())
        assertTrue(result.path("ready").isBoolean)
    }

    @Test
    fun `build_readiness - exactly one target, and an unknown level`() {
        lateinit var build: Build
        asAdmin { project { branch { build = build("1") } } }
        val args = arrayOf("project" to build.project.name, "branch" to build.branch.name, "build" to build.name)
        assertEquals("Exactly one of 'promotionLevel' or 'environment' must be given", failure("build_readiness", *args))
        assertEquals(
            "Promotion level 'NONE' not found on branch '${build.branch.name}' of project '${build.project.name}'",
            failure("build_readiness", *args, "promotionLevel" to "NONE"),
        )
    }

    @Test
    fun `changes_since_deployed - no baseline yet, and the same build`() {
        lateinit var build: Build
        asAdmin {
            project {
                branch {
                    promotionLevel("SILVER")
                    val gold = promotionLevel("GOLD")
                    build = build("1")
                    build("2") { promote(gold) }
                }
            }
        }
        val args = arrayOf("project" to build.project.name, "branch" to build.branch.name)
        val none = success("changes_since_deployed", *args, "build" to "1", "promotionLevel" to "SILVER")
        assertTrue(none.path("baseline").isNull)
        assertEquals("No build of branch '${build.branch.name}' has been promoted to SILVER yet", none.path("reason").asString())
        assertEquals("1", none.path("candidate").path("name").asString())

        val same = success("changes_since_deployed", *args, "build" to "2", "promotionLevel" to "GOLD")
        assertEquals("promotionLevel", same.path("baseline").path("via").asString())
        assertEquals("GOLD", same.path("baseline").path("target").asString())
        assertEquals(0, same.path("totalCommits").asInt())
        assertEquals(listOf("baseline", "candidate", "commits", "issues", "linkChanges", "truncated", "totalCommits"), same.keys())
    }

    @Test
    fun `deployments - a project without slots`() {
        val project = asAdmin { project() }
        val result = success("deployments", "project" to project.name)
        assertEquals(project.name, result.path("project").asString())
        assertEquals(0, result.path("environments").size())
        assertEquals(
            "No slot for project '${project.name}' in environment 'production'",
            failure("deployments", "project" to project.name, "environment" to "production"),
        )
    }

}
