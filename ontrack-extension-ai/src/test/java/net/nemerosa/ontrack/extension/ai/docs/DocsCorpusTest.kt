package net.nemerosa.ontrack.extension.ai.docs

import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DocsCorpusTest {

    private val corpus: DocsCorpus by lazy {
        assertNotNull(DocsCorpus.load(Path.of("src/test/resources/docs-corpus")))
    }

    @Test
    fun `Loading the corpus, a page of the index without a file is left out`() {
        assertEquals("6.1.0-test", corpus.version)
        assertEquals(
            listOf(
                "content/start/getting-started.md",
                "content/integrations/auto-versioning/auto-versioning.md",
                "content/generated/templating/functions/templating-function-datetime.md",
            ),
            corpus.pages.map { it.path },
        )
    }

    @Test
    fun `No corpus in a directory without an index`() {
        assertNull(DocsCorpus.load(Path.of("src/test/resources/no-such-corpus")))
    }

    @Test
    fun `Sections, a heading in a code block not being one`() {
        val page = assertNotNull(corpus.findPage("content/start/getting-started.md"))
        assertEquals(
            listOf(null, "installing-with-helm", "installing-with-docker-compose"),
            page.sections.map { it.anchor },
        )
        assertTrue(page.sections[1].ownText.contains("# Not a heading"))
        assertTrue(page.sections[0].ownText.startsWith("# Getting started"))
    }

    @Test
    fun `Custom anchors and duplicate headings`() {
        val page = assertNotNull(corpus.findPage("content/integrations/auto-versioning/auto-versioning.md"))
        assertEquals(
            listOf(null, "av-config", "post-processing", "notifications", "notifications_1"),
            page.sections.map { it.anchor },
        )
        assertEquals("Configuration of the auto-versioning", page.sections[1].heading)
    }

    @Test
    fun `A section with its subsections`() {
        val page = assertNotNull(corpus.findPage("content/integrations/auto-versioning/auto-versioning.md"))
        assertEquals(listOf("av-config", "post-processing"), page.section("av-config")?.map { it.anchor })
        assertEquals(listOf("post-processing"), page.section("#post-processing")?.map { it.anchor })
        assertNull(page.section("unknown"))
    }

    @Test
    fun `Slugs as mkdocs makes them`() {
        assertEquals("installing-with-helm", DocsCorpus.slugify("Installing with Helm"))
        assertEquals("the-ci-config-file", DocsCorpus.slugify("The `ci-config` file"))
        assertEquals("links-more", DocsCorpus.slugify("[Links](x.md) & more"))
        assertEquals("ete", DocsCorpus.slugify("Été"))
    }

    @Test
    fun `Finding a page the way a model may name it`() {
        val expected = "content/integrations/auto-versioning/auto-versioning.md"
        listOf(
            expected,
            "/$expected",
            "integrations/auto-versioning/auto-versioning",
            "content/integrations/auto-versioning/auto-versioning.html",
            "https://docs.yontrack.com/yontrack/ref/latest/content/integrations/auto-versioning/auto-versioning.html#av-config",
            "auto-versioning.md",
        ).forEach { path ->
            assertEquals(expected, corpus.findPage(path)?.path, path)
        }
        assertNull(corpus.findPage("content/unknown.md"))
    }

    @Test
    fun `Search ranks the pages about the keywords first`() {
        val hits = corpus.search("auto-versioning configuration", 5)
        assertEquals("content/integrations/auto-versioning/auto-versioning.md", hits.first().page.path)
        assertEquals("av-config", hits.first().section.anchor)
    }

    @Test
    fun `Search finds a generated page by its name`() {
        val hits = corpus.search("datetime", 5)
        assertEquals("content/generated/templating/functions/templating-function-datetime.md", hits.first().page.path)
    }

    @Test
    fun `Search with no matching keyword`() {
        assertTrue(corpus.search("zzzunknown", 5).isEmpty())
        assertTrue(corpus.search("!!", 5).isEmpty())
    }

    @Test
    fun `Search limit`() {
        assertEquals(2, corpus.search("auto-versioning", 2).size)
    }

    @Test
    fun `Excerpt of a hit`() {
        val hit = corpus.search("helm", 1).first()
        assertTrue(hit.excerpt.contains("Helm"), hit.excerpt)
    }
}
