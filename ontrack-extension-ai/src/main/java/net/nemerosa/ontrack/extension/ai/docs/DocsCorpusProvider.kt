package net.nemerosa.ontrack.extension.ai.docs

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.nio.file.Path

/**
 * The [documentation corpus][DocsCorpus] of this instance, loaded from
 * `ontrack.config.extension.ai.docs.directory` on first use (#2313).
 *
 * The corpus is kept in memory, which ADR 0021 allows: it is no database data but files of the image,
 * the same on every replica, which never change while the instance runs.
 */
@Component
class DocsCorpusProvider(
    private val config: AIConfigProperties,
) {

    private val logger = LoggerFactory.getLogger(DocsCorpusProvider::class.java)

    /**
     * The corpus, `null` when the directory holds none - a development instance run from the sources
     */
    val corpus: DocsCorpus? by lazy {
        val directory = Path.of(config.docs.directory)
        val loaded = try {
            DocsCorpus.load(directory)
        } catch (any: Exception) {
            logger.error("Cannot load the documentation corpus from $directory", any)
            null
        }
        if (loaded == null) {
            logger.warn("No documentation corpus in $directory: the documentation tools are not available.")
        } else {
            logger.info("Documentation corpus ${loaded.version}: ${loaded.pages.size} pages from $directory")
        }
        loaded
    }

    /**
     * The corpus, or an error for the model when there is none
     */
    fun required(): DocsCorpus = corpus ?: throw DocsNotAvailableException()

    /**
     * URL of a page in the published documentation
     *
     * @param path Path of the page, `content/start/getting-started.md`
     * @param anchor Anchor of a section of the page, if any
     */
    fun url(path: String, anchor: String? = null): String {
        val base = config.docs.baseUrl.let { if (it.endsWith("/")) it else "$it/" }
        val page = path.removeSuffix(".md") + ".html"
        return base + page + (anchor?.takeIf { it.isNotBlank() }?.let { "#$it" } ?: "")
    }
}
