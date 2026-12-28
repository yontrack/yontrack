package net.nemerosa.ontrack.extension.ai.docs

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * The documentation of this instance is not available: no corpus was found.
 */
class DocsNotAvailableException : AIToolException(
    "The Yontrack documentation is not available on this instance. Say so to the user, and point them " +
            "to https://docs.yontrack.com."
)

/**
 * `search_docs`: searches the documentation of this version of Yontrack (#2313).
 */
@Component
class DocsSearchAITool(
    private val provider: DocsCorpusProvider,
) : AITool {

    override val name = NAME

    override val description = """
        Searches the Yontrack documentation of this version - user guide, configuration, integrations
        and the generated reference (events, properties, notifications, templating, workflow nodes,
        CI configuration conditions, metrics, configuration properties) - by keywords, the best
        sections first. Use it for any question about how to use, set up or configure Yontrack, then
        read the pages you need with `${DocsReadAITool.NAME}`. Each hit gives the `path` of its page,
        its `title`, `breadcrumb`, the `section` (an anchor, to read only that section), its
        `heading`, an `excerpt` and the `url` of the published page, to cite.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "query": {
                    "type": "string",
                    "minLength": 1,
                    "description": "Keywords, for example: auto versioning configuration"
                },
                "limit": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": $MAX_LIMIT,
                    "description": "Maximum number of hits, $DEFAULT_LIMIT by default"
                }
            },
            "required": ["query"],
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val corpus = provider.required()
        val query = input.path("query").asString()
        val limit = input.path("limit").takeIf { it.isInt }?.asInt() ?: DEFAULT_LIMIT
        if (DocsCorpus.tokenize(query).isEmpty()) {
            throw AIToolException("The query must contain at least one word.")
        }
        val hits = corpus.search(query, limit)
        return mapOf(
            "version" to corpus.version,
            "hits" to hits.map { hit ->
                mapOf(
                    "path" to hit.page.path,
                    "title" to hit.page.title,
                    "breadcrumb" to hit.page.breadcrumb,
                    "section" to hit.section.anchor,
                    "heading" to hit.section.heading,
                    "excerpt" to hit.excerpt,
                    "url" to provider.url(hit.page.path, hit.section.anchor),
                )
            },
        ).asJson()
    }

    companion object {
        const val NAME = "search_docs"
        const val DEFAULT_LIMIT = 8
        const val MAX_LIMIT = 20
    }
}

/**
 * `read_doc`: reads a page of the documentation, or one of its sections (#2313).
 *
 * A page too large for a tool result is cut at a section boundary: the result lists the sections
 * left out, which the model reads one by one.
 */
@Component
class DocsReadAITool(
    private val provider: DocsCorpusProvider,
    private val config: AIConfigProperties,
) : AITool {

    override val name = NAME

    override val description = """
        Reads a page of the Yontrack documentation of this version, as markdown, or only one of its
        sections. `path` is the path of a page, as `${DocsSearchAITool.NAME}` gives it; `section` the
        anchor of a section, as a hit gives it, to read it with its subsections. A page too long is
        cut at a section boundary: `truncated` is then true, and `remainingSections` lists the
        sections left out, to read with `section`. Cite the `url` of what you used.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "path": {
                    "type": "string",
                    "minLength": 1,
                    "description": "Path of the page, for example: content/integrations/auto-versioning/auto-versioning.md"
                },
                "section": {
                    "type": "string",
                    "description": "Anchor of a section of the page, to read only that section"
                }
            },
            "required": ["path"],
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val corpus = provider.required()
        val path = input.path("path").asString()
        val anchor = input.path("section").takeIf { it.isString }?.asString()?.takeIf { it.isNotBlank() }
        val page = corpus.findPage(path)
            ?: throw AIToolException("No page of the documentation at `$path`: find it with `${DocsSearchAITool.NAME}`.")
        val sections = if (anchor != null) {
            page.section(anchor) ?: throw AIToolException(
                "No section `$anchor` in `${page.path}`. Its sections: " +
                        page.sections.mapNotNull { it.anchor }.joinToString(", ") { "`$it`" }
            )
        } else {
            page.sections
        }
        val cut = cut(sections, (config.toolResultMaxSize - RESERVE).coerceAtLeast(MIN_BUDGET))
        return mapOf(
            "version" to corpus.version,
            "path" to page.path,
            "title" to page.title,
            "breadcrumb" to page.breadcrumb,
            "section" to anchor,
            "url" to provider.url(page.path, anchor),
            "content" to cut.content,
            "truncated" to (cut.remaining.isNotEmpty() || cut.textCut),
            "remainingSections" to cut.remaining.map { mapOf("section" to it.anchor, "heading" to it.heading) },
        ).asJson()
    }

    /**
     * What fits of some sections
     *
     * @property content Markdown of the sections which fit
     * @property remaining Sections left out
     * @property textCut Whether the text of the first section itself was cut, being too long alone
     */
    class Cut(val content: String, val remaining: List<DocSection>, val textCut: Boolean)

    companion object {
        const val NAME = "read_doc"

        /** Room kept in a result for its fields other than the content, and for its JSON escaping */
        private const val RESERVE = 4_000

        /** Smallest budget of a content */
        private const val MIN_BUDGET = 1_000

        /**
         * The first [sections] which fit in [budget] characters, whole. When the first one alone does
         * not fit, its beginning, cut at the end of a paragraph if possible.
         */
        fun cut(sections: List<DocSection>, budget: Int): Cut {
            val included = mutableListOf<String>()
            var size = 0
            var index = 0
            while (index < sections.size) {
                val text = sections[index].ownText
                val added = text.length + if (included.isEmpty()) 0 else 2
                if (size + added > budget) break
                included += text
                size += added
                index++
            }
            if (included.isEmpty() && sections.isNotEmpty()) {
                val text = sections.first().ownText
                val paragraph = text.lastIndexOf("\n\n", budget)
                val end = if (paragraph > budget / 2) paragraph else budget
                return Cut(text.take(end), sections.drop(1), textCut = true)
            }
            return Cut(included.joinToString("\n\n"), sections.drop(index), textCut = false)
        }
    }
}
