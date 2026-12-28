package net.nemerosa.ontrack.extension.ai.docs

import net.nemerosa.ontrack.json.parseAsJson
import java.nio.file.Files
import java.nio.file.Path
import java.text.Normalizer
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.math.ln

/**
 * The documentation of this version of Yontrack, as the assistant and the MCP server read it (#2313):
 * the markdown of its pages, as mkdocs renders them, cut into sections and indexed for a search by
 * keywords.
 *
 * Written by the `hooks/corpus.py` hook of the mkdocs build, see `ontrack-docs`: `index.json` lists
 * the pages - path, title and breadcrumb - and `pages/<path>` holds the markdown of each one.
 *
 * @property version Version of the documentation
 * @property pages Pages, in the order of the index
 */
class DocsCorpus(
    val version: String,
    val pages: List<DocPage>,
) {

    private val pagesByPath = pages.associateBy { it.path }

    /**
     * The sections, as the search scores them
     */
    private val entries: List<Entry> = pages.flatMap { page ->
        page.sections.map { section ->
            val heading = section.heading ?: page.title
            // The title of the page and its breadcrumb count for every section of the page, the heading
            // more: they say what the section is about.
            val titleTerms = tokenize((page.breadcrumb + page.title + heading).joinToString(" "))
            val headingTerms = tokenize(heading)
            val terms = titleTerms + headingTerms + headingTerms + tokenize(section.ownText)
            Entry(page, section, terms.groupingBy { it }.eachCount(), terms.size)
        }
    }

    private val averageLength: Double = entries.map { it.length }.average().takeIf { !it.isNaN() } ?: 1.0

    private val documentFrequencies: Map<String, Int> =
        entries.flatMap { it.frequencies.keys }.groupingBy { it }.eachCount()

    /**
     * Finds a page by its path, as given by the index (`content/start/getting-started.md`), or as a
     * model may give it: without `content/`, without `.md`, with `.html`, with a leading `/`, or as the
     * URL of the published page.
     */
    fun findPage(path: String): DocPage? {
        var p = path.trim().substringBefore('#').substringBefore('?')
        p = p.replace(Regex("^[a-z]+://[^/]+/"), "")
        p = p.substringAfter("/ref/latest/", p)
        p = p.trimStart('/')
        if (p.endsWith(".html")) p = p.removeSuffix(".html") + ".md"
        if (!p.endsWith(".md")) p = "${p.trimEnd('/')}.md"
        return pagesByPath[p]
            ?: pagesByPath["content/$p"]
            ?: pagesByPath[p.removeSuffix(".md") + "/index.md"]
            ?: pagesByPath["content/" + p.removeSuffix(".md") + "/index.md"]
            ?: pages.firstOrNull { it.path.endsWith("/$p") }
    }

    /**
     * Searches the sections by keywords (BM25), the best first.
     *
     * @param query Keywords
     * @param limit Maximum number of hits
     * @return Hits, the best first, none when no keyword matches
     */
    fun search(query: String, limit: Int): List<DocHit> {
        val terms = tokenize(query).distinct()
        if (terms.isEmpty()) return emptyList()
        val count = entries.size.toDouble()
        return entries.mapNotNull { entry ->
            var score = 0.0
            for (term in terms) {
                val frequency = entry.frequencies[term] ?: continue
                val df = documentFrequencies[term] ?: continue
                val idf = ln(1.0 + (count - df + 0.5) / (df + 0.5))
                score += idf * (frequency * (K1 + 1)) /
                        (frequency + K1 * (1 - B + B * entry.length / averageLength))
            }
            if (score > 0 && entry.page.titleTerms.containsAll(terms)) score *= TITLE_BOOST
            if (entry.page.generated) score *= GENERATED_WEIGHT
            if (score > 0) DocHit(entry.page, entry.section, score, excerpt(entry.section.ownText, terms)) else null
        }
            .sortedByDescending { it.score }
            // Several pages rather than every section of one
            .groupBy { it.page.path }.values.flatMap { it.take(MAX_HITS_PER_PAGE) }
            .sortedByDescending { it.score }
            .take(limit)
    }

    private class Entry(
        val page: DocPage,
        val section: DocSection,
        val frequencies: Map<String, Int>,
        val length: Int,
    )

    companion object {

        private const val K1 = 1.2
        private const val B = 0.75

        /**
         * Weight of the score of a generated page: the reference of one item, which a guide of the
         * same subject - where to start - goes before
         */
        private const val GENERATED_WEIGHT = 0.7

        /** Boost of the sections of a page whose title holds every keyword: the page about them */
        private const val TITLE_BOOST = 1.5

        /** Maximum number of sections of one page in the hits */
        private const val MAX_HITS_PER_PAGE = 2

        /** Length of an excerpt of a hit */
        private const val EXCERPT_LENGTH = 300

        private val TOKEN = Regex("[\\p{L}\\p{N}]+")

        private val HEADING = Regex("^(#{1,6})[ \\t]+(.+?)[ \\t]*#*[ \\t]*$")
        private val FENCE = Regex("^[ \\t]*(```|~~~)")
        private val CUSTOM_ID = Regex("\\{[^}]*#([\\w-]+)[^}]*}\\s*$")
        private val ATTRIBUTES = Regex("\\s*\\{[^}]*}\\s*$")

        /**
         * Loads the corpus written in a directory.
         *
         * @return The corpus, or `null` when the directory has no `index.json`
         */
        fun load(directory: Path): DocsCorpus? {
            val index = directory.resolve("index.json")
            if (!directory.isDirectory() || !index.isRegularFile()) return null
            val json = index.readText().parseAsJson()
            val pagesDir = directory.resolve("pages")
            val pages = json.path("pages").values().mapNotNull { node ->
                val path = node.path("path").asString()
                val file = pagesDir.resolve(path)
                if (Files.isRegularFile(file)) {
                    DocPage(
                        path = path,
                        title = node.path("title").asString(),
                        breadcrumb = node.path("breadcrumb").values().map { it.asString() },
                        sections = sections(file.readText()),
                    )
                } else {
                    null
                }
            }
            return DocsCorpus(json.path("version").asString("dev"), pages)
        }

        /**
         * Words of a text, in lower case
         */
        fun tokenize(text: String): List<String> =
            TOKEN.findAll(text.lowercase()).map { it.value }.toList()

        /**
         * Anchor of a heading, as mkdocs (Python-Markdown `toc`) makes it: ASCII, lower case, its
         * punctuation removed, its spaces and dashes as one `-`.
         */
        fun slugify(heading: String): String {
            val text = plain(heading)
            val ascii = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(Regex("[^\\x00-\\x7F]"), "")
            return ascii.replace(Regex("[^\\w\\s-]"), "").trim().lowercase().replace(Regex("[-\\s]+"), "-")
        }

        /**
         * A heading without its markdown: code, links, emphasis, attributes
         */
        private fun plain(heading: String): String =
            heading
                .replace(ATTRIBUTES, "")
                .replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1")
                .replace("`", "")
                .replace(Regex("(\\*\\*|__|\\*)"), "")
                .trim()

        /**
         * Cuts the markdown of a page into sections, one per heading, the text before the first heading
         * other than the title being the first section, without a heading. Headings in code blocks are
         * not headings.
         */
        fun sections(markdown: String): List<DocSection> {
            val sections = mutableListOf<DocSection>()
            val anchors = mutableMapOf<String, Int>()
            var heading: String? = null
            var anchor: String? = null
            var level = 0
            var lines = mutableListOf<String>()
            var inFence = false

            fun flush() {
                val text = lines.joinToString("\n").trim('\n')
                if (heading != null || text.isNotBlank()) {
                    sections += DocSection(anchor, heading, level, text)
                }
            }

            markdown.lines().forEach { line ->
                if (FENCE.containsMatchIn(line)) inFence = !inFence
                val match = if (inFence) null else HEADING.matchEntire(line)
                if (match != null && match.groupValues[1].length > 1) {
                    flush()
                    level = match.groupValues[1].length
                    val raw = match.groupValues[2]
                    heading = plain(raw)
                    val base = CUSTOM_ID.find(raw)?.groupValues?.get(1) ?: slugify(raw)
                    val seen = anchors[base]
                    anchor = if (seen == null) base else "${base}_$seen"
                    anchors[base] = (seen ?: 0) + 1
                    lines = mutableListOf(line)
                } else {
                    lines += line
                }
            }
            flush()
            return sections
        }

        /**
         * Some text of a section around the first keyword it holds
         */
        private fun excerpt(text: String, terms: List<String>): String {
            val flat = text.replace(Regex("\\s+"), " ").trim()
            if (flat.length <= EXCERPT_LENGTH) return flat
            val lower = flat.lowercase()
            val position = terms.map { lower.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
            val start = (position - EXCERPT_LENGTH / 3).coerceAtLeast(0)
            val end = (start + EXCERPT_LENGTH).coerceAtMost(flat.length)
            return (if (start > 0) "…" else "") + flat.substring(start, end).trim() + (if (end < flat.length) "…" else "")
        }
    }
}

/**
 * A page of the documentation.
 *
 * @property path Path of the page in the documentation: `content/start/getting-started.md`
 * @property title Title of the page
 * @property breadcrumb Sections of the navigation the page is in, the outermost first
 * @property sections Its sections, in order
 */
class DocPage(
    val path: String,
    val title: String,
    val breadcrumb: List<String>,
    val sections: List<DocSection>,
) {
    /**
     * Whether the page is part of the generated reference
     */
    val generated: Boolean get() = path.startsWith("content/generated/")

    /**
     * Words of the title
     */
    val titleTerms: Set<String> by lazy { DocsCorpus.tokenize(title).toSet() }

    /**
     * Markdown of the whole page
     */
    val markdown: String get() = sections.joinToString("\n\n") { it.ownText }

    /**
     * A section and its subsections, by the anchor of its heading
     *
     * @return The markdown of the section with its subsections, `null` when the page has no such section
     */
    fun section(anchor: String): List<DocSection>? {
        val index = sections.indexOfFirst { it.anchor == anchor.removePrefix("#") }
        if (index < 0) return null
        val level = sections[index].level
        val following = sections.drop(index + 1).takeWhile { it.level > level }
        return listOf(sections[index]) + following
    }
}

/**
 * A section of a page: a heading and its text up to the next heading.
 *
 * @property anchor Anchor of the heading, `null` for the text before the first heading
 * @property heading Text of the heading, `null` for the text before the first heading
 * @property level Level of the heading (2 for `##`), 0 without a heading
 * @property ownText Markdown of the section, its heading included, not its subsections
 */
class DocSection(
    val anchor: String?,
    val heading: String?,
    val level: Int,
    val ownText: String,
)

/**
 * A section found by a search
 */
class DocHit(
    val page: DocPage,
    val section: DocSection,
    val score: Double,
    val excerpt: String,
)
