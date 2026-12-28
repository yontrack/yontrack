package net.nemerosa.ontrack.extension.ai.docs

import net.nemerosa.ontrack.extension.ai.tool.AIToolExecutor
import net.nemerosa.ontrack.extension.ai.tool.AIToolOutcome
import net.nemerosa.ontrack.extension.ai.tool.AIToolRegistry
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.json.asJson
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The documentation tools as the engine and the MCP server call them (#2313): registered, their input
 * validated, run as a user narrowed to read-only, on the corpus of the configured directory.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.docs.directory=src/test/resources/docs-corpus",
        "ontrack.config.extension.ai.docs.base-url=https://docs.example.com/ref/",
    ]
)
class DocsAIToolsIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var toolRegistry: AIToolRegistry

    @Autowired
    private lateinit var toolExecutor: AIToolExecutor

    @Test
    fun `The documentation tools are registered`() {
        assertNotNull(toolRegistry.findTool(DocsSearchAITool.NAME))
        assertNotNull(toolRegistry.findTool(DocsReadAITool.NAME))
    }

    @Test
    fun `Searching and reading the documentation as a read-only user`() {
        asUser {
            securityService.asReadOnly {
                val search = toolExecutor.call(DocsSearchAITool.NAME, mapOf("query" to "helm").asJson())
                assertIs<AIToolOutcome.Success>(search, search.toString())
                val hit = search.result.path("hits").path(0)
                assertEquals("content/start/getting-started.md", hit.path("path").asString())
                assertEquals(
                    "https://docs.example.com/ref/content/start/getting-started.html#installing-with-helm",
                    hit.path("url").asString(),
                )

                val read = toolExecutor.call(
                    DocsReadAITool.NAME,
                    mapOf("path" to hit.path("path").asString(), "section" to hit.path("section").asString()).asJson(),
                )
                assertIs<AIToolOutcome.Success>(read, read.toString())
                assertTrue(read.result.path("content").asString().contains("Helm chart"))
            }
        }
    }

    @Test
    fun `The input of a documentation tool is validated`() {
        assertTrue(toolRegistry.validateInput(DocsSearchAITool.NAME, mapOf("limit" to 3).asJson()).isNotEmpty())
        assertTrue(toolRegistry.validateInput(DocsReadAITool.NAME, mapOf("path" to "x", "other" to 1).asJson()).isNotEmpty())
    }
}
