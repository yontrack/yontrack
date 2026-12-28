package net.nemerosa.ontrack.extension.ai.docs

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import tools.jackson.databind.JsonNode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DocsAIToolsTest {

    private fun config(directory: String = "src/test/resources/docs-corpus", maxSize: Int = 20_000) =
        AIConfigProperties().apply {
            docs.directory = directory
            docs.baseUrl = "https://docs.example.com/ref"
            toolResultMaxSize = maxSize
        }

    private fun tools(config: AIConfigProperties = config()): Pair<DocsSearchAITool, DocsReadAITool> {
        val provider = DocsCorpusProvider(config)
        return DocsSearchAITool(provider) to DocsReadAITool(provider, config)
    }

    private fun input(vararg pairs: Pair<String, Any?>): JsonNode = mapOf(*pairs).asJson()

    @Test
    fun `search_docs gives the path, the section and the URL`() {
        val (search, _) = tools()
        val result = search.execute(input("query" to "helm"))
        assertEquals("6.1.0-test", result.path("version").asString())
        val hit = result.path("hits").path(0)
        assertEquals("content/start/getting-started.md", hit.path("path").asString())
        assertEquals("installing-with-helm", hit.path("section").asString())
        assertEquals("Installing with Helm", hit.path("heading").asString())
        assertEquals("Installation", hit.path("title").asString())
        assertEquals("Getting started", hit.path("breadcrumb").path(0).asString())
        assertEquals(
            "https://docs.example.com/ref/content/start/getting-started.html#installing-with-helm",
            hit.path("url").asString(),
        )
    }

    @Test
    fun `read_doc reads a whole page`() {
        val (_, read) = tools()
        val result = read.execute(input("path" to "start/getting-started"))
        assertEquals("content/start/getting-started.md", result.path("path").asString())
        assertEquals("https://docs.example.com/ref/content/start/getting-started.html", result.path("url").asString())
        assertTrue(result.path("content").asString().contains("Docker Compose"))
        assertFalse(result.path("truncated").asBoolean())
    }

    @Test
    fun `read_doc reads a section with its subsections`() {
        val (_, read) = tools()
        val result = read.execute(
            input("path" to "content/integrations/auto-versioning/auto-versioning.md", "section" to "av-config")
        )
        val content = result.path("content").asString()
        assertTrue(content.contains("Post-processing"))
        assertFalse(content.contains("Notifications"))
        assertTrue(result.path("url").asString().endsWith("#av-config"))
    }

    @Test
    fun `read_doc with an unknown page or section`() {
        val (_, read) = tools()
        assertThrows<AIToolException> { read.execute(input("path" to "content/unknown.md")) }
        val error = assertThrows<AIToolException> {
            read.execute(input("path" to "content/start/getting-started.md", "section" to "nope"))
        }
        assertTrue(error.message!!.contains("installing-with-helm"))
    }

    @Test
    fun `No corpus, the tools say the documentation is not available`() {
        val (search, read) = tools(config(directory = "src/test/resources/no-such-corpus"))
        assertThrows<DocsNotAvailableException> { search.execute(input("query" to "helm")) }
        assertThrows<DocsNotAvailableException> { read.execute(input("path" to "x")) }
    }

    @Test
    fun `A page too large is cut at a section boundary`() {
        val sections = (1..5).map { DocSection("s$it", "S$it", 2, "## S$it\n\n" + "x".repeat(100)) }
        val cut = DocsReadAITool.cut(sections, 250)
        assertEquals(2, cut.content.split("## ").size - 1)
        assertEquals(listOf("s3", "s4", "s5"), cut.remaining.map { it.anchor })
        assertFalse(cut.textCut)
    }

    @Test
    fun `A section too large alone is cut at a paragraph`() {
        val text = "## S1\n\n" + "a".repeat(150) + "\n\n" + "b".repeat(150)
        val sections = listOf(DocSection("s1", "S1", 2, text), DocSection("s2", "S2", 2, "## S2"))
        val cut = DocsReadAITool.cut(sections, 200)
        assertTrue(cut.textCut)
        assertFalse(cut.content.contains("b"))
        assertEquals(listOf("s2"), cut.remaining.map { it.anchor })
    }

    @Test
    fun `Everything fits`() {
        val sections = listOf(DocSection(null, null, 0, "Intro"), DocSection("a", "A", 2, "## A"))
        val cut = DocsReadAITool.cut(sections, 1000)
        assertEquals("Intro\n\n## A", cut.content)
        assertTrue(cut.remaining.isEmpty())
    }
}
