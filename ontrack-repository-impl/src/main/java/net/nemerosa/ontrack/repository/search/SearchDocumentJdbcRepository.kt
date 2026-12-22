package net.nemerosa.ontrack.repository.search

import net.nemerosa.ontrack.model.structure.ProjectEntityID
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.SearchDocument
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Types
import java.time.LocalDateTime
import javax.sql.DataSource

/**
 * The one place where the SQL of the search lives. Indexers only describe documents.
 */
@Repository
class SearchDocumentJdbcRepository(
    dataSource: DataSource,
) : AbstractJdbcRepository(dataSource), SearchDocumentRepository {

    companion object {
        private const val INSERT = """
            INSERT INTO SEARCH_DOCUMENTS (TYPE, KEY, PROJECT_ID, ENTITY_TYPE, ENTITY_ID, TITLE, IDENTIFIERS, TEXT, DATA, UPDATED_AT, INDEXED_AT)
            VALUES (:type, :key, :projectId, :entityType, :entityId, :title, :identifiers, :text, CAST(:data AS JSONB), :updatedAt, :indexedAt)
        """
    }

    override fun save(documents: List<SearchDocument>, indexedAt: LocalDateTime) {
        if (documents.isEmpty()) return
        namedParameterJdbcTemplate.batchUpdate(
            """
                $INSERT
                ON CONFLICT (TYPE, KEY) DO UPDATE SET
                    PROJECT_ID = EXCLUDED.PROJECT_ID,
                    ENTITY_TYPE = EXCLUDED.ENTITY_TYPE,
                    ENTITY_ID = EXCLUDED.ENTITY_ID,
                    TITLE = EXCLUDED.TITLE,
                    IDENTIFIERS = EXCLUDED.IDENTIFIERS,
                    TEXT = EXCLUDED.TEXT,
                    DATA = EXCLUDED.DATA,
                    UPDATED_AT = EXCLUDED.UPDATED_AT,
                    INDEXED_AT = EXCLUDED.INDEXED_AT
            """,
            params(documents, indexedAt)
        )
    }

    override fun insertIfAbsent(documents: List<SearchDocument>, indexedAt: LocalDateTime): Int {
        if (documents.isEmpty()) return 0
        return namedParameterJdbcTemplate.batchUpdate(
            """
                $INSERT
                ON CONFLICT (TYPE, KEY) DO NOTHING
            """,
            params(documents, indexedAt)
        ).sumOf { count -> count.coerceAtLeast(0) }
    }

    private fun params(documents: List<SearchDocument>, indexedAt: LocalDateTime) =
        documents.map { document ->
            MapSqlParameterSource()
                .addValue("type", document.type)
                .addValue("key", document.key)
                .addValue("projectId", document.projectId, Types.INTEGER)
                .addValue("entityType", document.entity?.type?.name, Types.VARCHAR)
                .addValue("entityId", document.entity?.id, Types.INTEGER)
                .addValue("title", document.title)
                .addValue("identifiers", SearchDocumentIdentifiers.encode(document.identifiers))
                .addValue("text", document.text, Types.VARCHAR)
                .addValue("data", writeJson(document.data))
                .addValue("updatedAt", document.updatedAt ?: indexedAt)
                .addValue("indexedAt", indexedAt)
        }.toTypedArray()

    override fun delete(type: String, key: String) {
        namedParameterJdbcTemplate.update(
            "DELETE FROM SEARCH_DOCUMENTS WHERE TYPE = :type AND KEY = :key",
            params("type", type).addValue("key", key)
        )
    }

    override fun deleteForEntity(entity: ProjectEntityID): Int {
        val params = params("entityType", entity.type.name).addValue("entityId", entity.id)
        return when (entity.type) {
            ProjectEntityType.BRANCH -> namedParameterJdbcTemplate.update(
                """
                    DELETE FROM SEARCH_DOCUMENTS
                    WHERE (ENTITY_TYPE = :entityType AND ENTITY_ID = :entityId)
                    OR (
                        ENTITY_TYPE = :buildType
                        AND ENTITY_ID IN (SELECT B.ID FROM BUILDS B WHERE B.BRANCHID = :entityId)
                    )
                """,
                params.addValue("buildType", ProjectEntityType.BUILD.name)
            )

            else -> namedParameterJdbcTemplate.update(
                "DELETE FROM SEARCH_DOCUMENTS WHERE ENTITY_TYPE = :entityType AND ENTITY_ID = :entityId",
                params
            )
        }
    }

    override fun deleteForProjectExcept(type: String, projectId: Int, keys: Collection<String>): Int =
        namedParameterJdbcTemplate.update(
            "DELETE FROM SEARCH_DOCUMENTS WHERE TYPE = :type AND PROJECT_ID = :projectId AND NOT (KEY = ANY(CAST(:keys AS TEXT[])))",
            params("type", type).addValue("projectId", projectId).addValue("keys", keys.toTypedArray())
        )

    override fun deleteIndexedBefore(type: String, time: LocalDateTime): Int =
        namedParameterJdbcTemplate.update(
            "DELETE FROM SEARCH_DOCUMENTS WHERE TYPE = :type AND INDEXED_AT < :time",
            params("type", type).addValue("time", time)
        )

    override fun deleteReferringIndexedBefore(type: String, path: List<String>, id: Int, time: LocalDateTime): Int =
        namedParameterJdbcTemplate.update(
            """
                DELETE FROM SEARCH_DOCUMENTS
                WHERE TYPE = :type
                  AND DATA #>> CAST(:path AS TEXT[]) = :id
                  AND INDEXED_AT < :time
            """,
            params("type", type)
                .addValue("path", (path + "id").toTypedArray())
                .addValue("id", id.toString())
                .addValue("time", time)
        )

    override fun findReferenceNames(projectIds: Collection<Int>, branchIds: Collection<Int>): List<SearchDocumentReferenceName> =
        namedParameterJdbcTemplate.query(
            """
                SELECT 'PROJECT' AS TYPE, p.ID, p.NAME, p.ID AS PROJECT_ID
                FROM PROJECTS p
                WHERE p.ID = ANY(CAST(:projectIds AS INT[]))
                UNION ALL
                SELECT 'BRANCH' AS TYPE, b.ID, b.NAME, b.PROJECTID AS PROJECT_ID
                FROM BRANCHES b
                WHERE b.ID = ANY(CAST(:branchIds AS INT[]))
            """,
            params("projectIds", projectIds.toTypedArray())
                .addValue("branchIds", branchIds.toTypedArray())
        ) { rs, _ ->
            SearchDocumentReferenceName(
                type = ProjectEntityType.valueOf(rs.getString("TYPE")),
                id = rs.getInt("ID"),
                name = rs.getString("NAME"),
                projectId = rs.getInt("PROJECT_ID"),
            )
        }

    override fun deleteAll(type: String): Int =
        namedParameterJdbcTemplate.update(
            "DELETE FROM SEARCH_DOCUMENTS WHERE TYPE = :type",
            params("type", type)
        )

    override fun search(
        query: String,
        scope: SearchDocumentScope,
        offset: Int,
        size: Int,
        perType: Int?,
        highlight: Boolean,
        countCap: Int,
    ): SearchDocumentPage? {
        val parsed = ParsedSearchQuery.parse(query) ?: return null
        if (scope.types.isEmpty()) {
            return SearchDocumentPage(total = 0, facets = emptyMap(), items = emptyList())
        }
        val statements = statements(parsed, scope, offset, size, perType, highlight, countCap)
        val facets = mutableMapOf<String, SearchDocumentCount>()
        val facet = { rs: ResultSet ->
            facets[rs.getString("TYPE")] = SearchDocumentCount(count = rs.getInt("N"), capped = rs.getBoolean("CAPPED"))
        }
        val items = if (statements.facets == null) {
            // Best rows of each type, each one carrying the count of its type: every type with a
            // candidate has at least one row, so the facets come with them, in one scan
            statements.rows?.let { rows ->
                namedParameterJdbcTemplate.query(rows.sql, rows.params) { rs, _ ->
                    facet(rs)
                    toHit(rs, highlight)
                }
            } ?: emptyList()
        } else {
            // Facets, and the total out of them
            namedParameterJdbcTemplate.query(statements.facets.sql, statements.facets.params) { rs ->
                facet(rs)
            }
            // Rows, unless there is no candidate at all
            if (facets.isEmpty() || statements.rows == null) {
                emptyList()
            } else {
                namedParameterJdbcTemplate.query(statements.rows.sql, statements.rows.params) { rs, _ ->
                    toHit(rs, highlight)
                }
            }
        }
        return SearchDocumentPage(
            total = facets.values.sumOf { it.count },
            facets = facets,
            items = items,
        )
    }

    override fun prepareSearchTransaction(workMem: String?) {
        // SET does not take a parameter, set_config does: `true` for the transaction only
        val settings = listOfNotNull(
            workMem?.takeIf { it.isNotBlank() }?.let { "work_mem" to it.trim() },
            // Planned with the values of the query: whether a tier reads its most recent matches
            // in order, or all of them through its index, depends on how frequent the word is
            "plan_cache_mode" to "force_custom_plan",
            // A search takes milliseconds: compiling it would cost more than it saves
            "jit" to "off",
        )
        settings.forEach { (name, value) ->
            namedParameterJdbcTemplate.queryForObject(
                "SELECT set_config(:name, :value, true)",
                params("name", name).addValue("value", value),
                String::class.java,
            )
        }
    }

    /**
     * The statements [search] runs for the same arguments, for the `searchPerfTest`, which
     * `EXPLAIN`s them. The SQL of the search lives in one place only.
     *
     * @return `null` if the query is too short to be searched, or if there is no type to search into
     */
    fun searchStatements(
        query: String,
        scope: SearchDocumentScope,
        offset: Int,
        size: Int,
        perType: Int?,
        highlight: Boolean,
        countCap: Int = SearchDocumentRepository.DEFAULT_COUNT_CAP,
    ): SearchDocumentStatements? {
        val parsed = ParsedSearchQuery.parse(query) ?: return null
        if (scope.types.isEmpty()) return null
        return statements(parsed, scope, offset, size, perType, highlight, countCap)
    }

    private fun statements(
        parsed: ParsedSearchQuery,
        scope: SearchDocumentScope,
        offset: Int,
        size: Int,
        perType: Int?,
        highlight: Boolean,
        countCap: Int,
    ): SearchDocumentStatements {
        val sql = SearchDocumentQuery(parsed, scope, countCap.coerceAtLeast(1))
        val rows = if (perType != null) {
            SearchDocumentStatement(
                sql = sql.rows(sql.perType, highlight),
                params = MapSqlParameterSource(sql.params.values).addValue("perType", perType),
            )
        } else if (size <= 0) {
            // Facets only
            null
        } else {
            SearchDocumentStatement(
                sql = sql.rows(sql.page, highlight),
                params = MapSqlParameterSource(sql.params.values).addValue("offset", offset).addValue("size", size),
            )
        }
        return SearchDocumentStatements(
            // The best rows of each type carry the facets
            facets = if (perType != null) null else SearchDocumentStatement(sql = sql.facets, params = sql.params),
            rows = rows,
        )
    }

    private fun toHit(rs: ResultSet, highlight: Boolean) = SearchDocumentHit(
        type = rs.getString("TYPE"),
        key = rs.getString("KEY"),
        projectId = rs.getInt("PROJECT_ID").takeIf { !rs.wasNull() },
        entity = rs.getString("ENTITY_TYPE")?.let { entityType ->
            ProjectEntityID(
                type = ProjectEntityType.valueOf(entityType),
                id = rs.getInt("ENTITY_ID"),
            )
        },
        title = rs.getString("TITLE"),
        text = rs.getString("TEXT"),
        data = readJson(rs, "DATA")!!,
        updatedAt = rs.getObject("UPDATED_AT", LocalDateTime::class.java),
        score = rs.getDouble("SCORE"),
        highlight = if (highlight) {
            rs.getString("HIGHLIGHT")?.let { SearchHeadline.parse(it) }?.takeIf { it.isNotEmpty() }
        } else {
            null
        },
    )

    /**
     * SQL of a search.
     *
     * The matches are the documents of the scope matching at least one of the tiers of the query,
     * each one with its tier, the strongest it matches. Each type is read on its own, in the
     * order of the ranking of the candidates - tier, then recency - and only up to the cap of the
     * counts, plus one to know whether it is capped: a frequent word never has all its matches
     * read (#1888). The trigram tier is a fallback, for the types having fewer than
     * [SearchDocumentRepository.SIMILARITY_FALLBACK_THRESHOLD] matches in the other tiers.
     *
     * The first matches of each type, up to the cap, are the candidates. Their relevance within
     * their tier (full-text rank, trigram similarity) is computed for them only. The ranking is:
     * tier, relevance within the tier, recency, then the display order of the type. There is no
     * precedence of a type over another before that: an exact build name beats a vague project
     * match.
     *
     * The other columns are read last, for the rows returned only.
     */
    private class SearchDocumentQuery(
        parsed: ParsedSearchQuery,
        scope: SearchDocumentScope,
        countCap: Int,
    ) {

        companion object {
            /**
             * Most recently updated first, in the order of `SEARCH_DOCUMENTS_IX_TYPE_RECENCY`
             */
            private const val RECENCY = "d.UPDATED_AT DESC, d.ID"

            /**
             * The same order, on an expression which the recency index cannot serve
             */
            private const val SORTED_RECENCY = "(d.UPDATED_AT + INTERVAL '0 second') DESC, d.ID"
        }

        private val fuzzyTypes = scope.types.filter { it !in scope.nonFuzzyTypes }

        private val similarity = SearchMatchTier.TRIGRAM in parsed.tiers && fuzzyTypes.isNotEmpty()

        val params = MapSqlParameterSource()
            .addValue("q", parsed.text)
            .addValue("exact", parsed.exactPattern)
            .addValue("titlePrefix", parsed.titlePrefixPattern)
            .addValue("identifierPrefix", parsed.identifierPrefixPattern)
            .addValue("tsq", parsed.tsQuery)
            .addValue("anyTsq", parsed.anyWordTsQuery)
            .addValue("headlineFrom", SearchHeadline.TRANSLATE_FROM)
            .addValue("headlineTo", SearchHeadline.TRANSLATE_TO)
            .addValue("headlineOptions", SearchHeadline.OPTIONS)
            .addValue("types", scope.types)
            .addValue("projectIds", scope.projectIds)
            .addValue("projectLessTypes", scope.projectLessTypes)
            .addValue("fallbackThreshold", SearchDocumentRepository.SIMILARITY_FALLBACK_THRESHOLD)
            .addValue("countCap", countCap)
            .addValue("capPlusOne", countCap + 1)

        /**
         * Conditions of the tiers other than the trigram one
         */
        private val strongConditions: List<Pair<SearchMatchTier, String>> =
            parsed.tiers.filter { it != SearchMatchTier.TRIGRAM }.map { tier ->
                tier to when (tier) {
                    SearchMatchTier.EXACT -> "d.IDENTIFIERS LIKE :exact"
                    SearchMatchTier.PREFIX -> "(lower(d.TITLE) LIKE :titlePrefix OR d.IDENTIFIERS LIKE :identifierPrefix)"
                    SearchMatchTier.FULL_TEXT -> "d.TSV @@ to_tsquery('simple', :tsq)"
                    SearchMatchTier.TRIGRAM -> error("Not a strong tier")
                }
            }

        private val strong = strongConditions.joinToString(" OR ", prefix = "(", postfix = ")") { it.second }

        /**
         * Relevance of a candidate `r` within its tier, `d` being its document
         */
        private val relevance = parsed.tiers.mapNotNull { tier ->
            when (tier) {
                SearchMatchTier.EXACT, SearchMatchTier.PREFIX -> null
                SearchMatchTier.FULL_TEXT -> "least(ts_rank(d.TSV, to_tsquery('simple', :tsq)), 0.999)"
                SearchMatchTier.TRIGRAM -> "least(greatest(word_similarity(:q, d.TITLE), word_similarity(:q, d.IDENTIFIERS)), 0.999)"
            }?.let { "WHEN ${tier.number} THEN $it" }
        }.takeIf { it.isNotEmpty() }?.joinToString(prefix = "CASE r.TIER ", separator = " ", postfix = " ELSE 0 END") ?: "0"

        private val access: String = run {
            val projectLess = if (scope.projectLessTypes.isEmpty()) {
                "FALSE"
            } else {
                "(d.PROJECT_ID IS NULL AND d.TYPE IN (:projectLessTypes))"
            }
            val projects = when {
                scope.allProjects -> "d.PROJECT_ID IS NOT NULL"
                scope.projectIds.isEmpty() -> "FALSE"
                else -> "d.PROJECT_ID IN (:projectIds)"
            }
            // Types visible in some of the visible projects only
            val restrictions = scope.restrictedTypes.entries.withIndex().joinToString("") { (index, entry) ->
                val (type, projectIds) = entry
                params.addValue("restrictedType$index", type)
                if (projectIds.isEmpty()) {
                    " AND (d.TYPE <> :restrictedType$index OR d.PROJECT_ID IS NULL)"
                } else {
                    params.addValue("restrictedProjectIds$index", projectIds)
                    " AND (d.TYPE <> :restrictedType$index OR d.PROJECT_ID IS NULL OR d.PROJECT_ID IN (:restrictedProjectIds$index))"
                }
            }
            "($projects OR $projectLess)$restrictions"
        }

        private val typeOrder = scope.types.withIndex().joinToString(
            prefix = "CASE c.TYPE ",
            separator = " ",
            postfix = " END"
        ) { (index, type) ->
            params.addValue("type$index", type)
            "WHEN :type$index THEN $index"
        }

        /**
         * The matches of one type, narrow - `ID`, `TYPE`, `TIER` and `UPDATED_AT` - read in the
         * order of the ranking of the candidates: tier, then recency.
         *
         * `s<n>` - the strong matches of the type: for each strong tier, its [countCap] + 1 most
         * recent matches, then the first [countCap] + 1 of them. Each tier reads at most
         * [countCap] + 1 documents, however frequent the word: Postgres reads the full-text
         * matches in the order of the recency index (`SEARCH_DOCUMENTS_IX_TYPE_RECENCY`) when
         * they are many, and through the index of the tier when they are few. `TYPE = :type`
         * restricts every read to the partition of the type (V87).
         *
         * `w<n>` - the trigram matches of a fuzzy type, a fallback: the scan is gated by a
         * condition on the strong matches of the type only, which Postgres evaluates once,
         * before the scan - it does not happen when the type has enough strong matches.
         */
        private fun typeMatches(index: Int, type: String): List<String> {
            params.addValue("type$index", type)
            val tiers = strongConditions.mapIndexed { i, (tier, condition) ->
                val stronger = strongConditions.take(i).joinToString(" OR ", prefix = " AND (", postfix = ") IS NOT TRUE") { it.second }
                // Only the full-text tier may have so many matches that reading them in the
                // order of the recency index is cheaper. The other ones are ordered on an
                // expression which this index cannot serve: they are always read through their
                // own index - a wrong guess of their frequency would otherwise read the whole type.
                val recency = if (tier == SearchMatchTier.FULL_TEXT) RECENCY else SORTED_RECENCY
                """
                    (
                        SELECT d.ID, d.TYPE, ${tier.number} AS TIER, d.UPDATED_AT
                        FROM SEARCH_DOCUMENTS d
                        WHERE d.TYPE = :type$index
                        AND $access
                        AND $condition${if (i > 0) stronger else ""}
                        ORDER BY $recency
                        LIMIT :capPlusOne
                    )
                """.trimIndent()
            }
            val strongMatches = """
                s$index AS MATERIALIZED (
                    SELECT x.ID, x.TYPE, x.TIER, x.UPDATED_AT
                    FROM (
                        ${tiers.joinToString("\nUNION ALL\n")}
                    ) x
                    ORDER BY x.TIER, x.UPDATED_AT DESC, x.ID
                    LIMIT :capPlusOne
                )
            """.trimIndent()
            return if (similarity && type in fuzzyTypes) {
                listOf(
                    strongMatches,
                    """
                        w$index AS MATERIALIZED (
                            SELECT d.ID, d.TYPE, ${SearchMatchTier.TRIGRAM.number} AS TIER, d.UPDATED_AT
                            FROM SEARCH_DOCUMENTS d
                            WHERE (SELECT COUNT(*) FROM s$index) < :fallbackThreshold
                            AND d.TYPE = :type$index
                            AND $access
                            AND (:q <% d.TITLE OR :q <% d.IDENTIFIERS)
                            AND $strong IS NOT TRUE
                            ORDER BY $SORTED_RECENCY
                            LIMIT :capPlusOne
                        )
                    """.trimIndent(),
                )
            } else {
                listOf(strongMatches)
            }
        }

        /**
         * All the matches, each type read on its own, up to its cap (see [typeMatches])
         */
        private val matches: String = run {
            val perType = scope.types.mapIndexed { index, type -> index to typeMatches(index, type) }
            val ctes = perType.flatMap { it.second }
            val union = perType.flatMap { (index, typeCtes) ->
                typeCtes.indices.map { i -> if (i == 0) "s$index" else "w$index" }
            }.joinToString("\nUNION ALL\n") { cte -> "SELECT m.ID, m.TYPE, m.TIER, m.UPDATED_AT FROM $cte m" }
            """
                WITH ${ctes.joinToString(",\n")},
                matches AS (
                    $union
                )
            """.trimIndent()
        }

        /**
         * The candidates: the first matches of each type, by tier then recency, up to the cap,
         * with their relevance and the capped count `N` of their type, `CAPPED` when it is.
         */
        private val candidates = """
            $matches,
            numbered AS MATERIALIZED (
                SELECT m.ID, m.TYPE, m.TIER, m.UPDATED_AT,
                       ROW_NUMBER() OVER (PARTITION BY m.TYPE ORDER BY m.TIER, m.UPDATED_AT DESC, m.ID) AS RN,
                       COUNT(*) OVER (PARTITION BY m.TYPE) AS TYPE_COUNT
                FROM matches m
            ),
            ranked AS MATERIALIZED (
                SELECT n.ID, n.TYPE, n.TIER, n.UPDATED_AT,
                       LEAST(n.TYPE_COUNT, :countCap) AS N,
                       n.TYPE_COUNT > :countCap AS CAPPED
                FROM numbered n
                WHERE n.RN <= :countCap
            ),
            candidates AS (
                SELECT r.ID, r.TYPE, r.TIER, r.UPDATED_AT, r.N, r.CAPPED,
                       $relevance AS RELEVANCE
                FROM ranked r
                JOIN SEARCH_DOCUMENTS d ON d.TYPE = r.TYPE AND d.ID = r.ID
            )
        """.trimIndent()

        private val ranking = "c.TIER, c.RELEVANCE DESC, c.UPDATED_AT DESC, $typeOrder, c.ID"

        /**
         * Score, the higher the better, carrying the tier: 4 for exact, 3 for prefix, [2, 3[ for
         * full-text, [1, 2[ for trigram.
         */
        private val score = "(${SearchMatchTier.entries.size + 1} - c.TIER + c.RELEVANCE)"

        /**
         * Capped count of the matches of each type
         */
        val facets = """
            $matches
            SELECT m.TYPE, LEAST(COUNT(*), :countCap) AS N, COUNT(*) > :countCap AS CAPPED
            FROM matches m
            GROUP BY m.TYPE
        """.trimIndent()

        /**
         * Candidates of a page, best first
         */
        val page = """
            SELECT c.*
            FROM candidates c
            ORDER BY $ranking
            OFFSET :offset LIMIT :size
        """.trimIndent()

        /**
         * Best candidates of each type. Each one carries the capped count of its type, which are
         * the facets, without a second scan of the matches.
         */
        val perType = """
            SELECT c.*
            FROM (
                SELECT c.*,
                       ROW_NUMBER() OVER (PARTITION BY c.TYPE ORDER BY $ranking) AS TYPE_RN
                FROM candidates c
            ) c
            WHERE c.TYPE_RN <= :perType
        """.trimIndent()

        /**
         * Complete query for some [rows][page] of the candidates: their documents, with their
         * `HIGHLIGHT` when asked for.
         *
         * `ts_headline` is expensive: it runs in an outer query, on the rows already selected -
         * never on the other candidates - and only on the free text matching one of the words of
         * the query.
         */
        fun rows(rows: String, highlight: Boolean): String {
            val highlighted = if (highlight) {
                """,
                    CASE WHEN d.TEXT IS NOT NULL AND to_tsvector('simple', d.TEXT) @@ to_tsquery('simple', :anyTsq)
                         THEN ts_headline('simple', translate(d.TEXT, :headlineFrom, :headlineTo), to_tsquery('simple', :anyTsq), :headlineOptions)
                    END AS HIGHLIGHT
                """
            } else {
                ""
            }
            return """
                $candidates
                SELECT d.ID, d.TYPE, d.KEY, d.PROJECT_ID, d.ENTITY_TYPE, d.ENTITY_ID, d.TITLE, d.TEXT, d.DATA, d.UPDATED_AT,
                       c.N, c.CAPPED, $score AS SCORE$highlighted
                FROM ($rows) c
                JOIN SEARCH_DOCUMENTS d ON d.TYPE = c.TYPE AND d.ID = c.ID
                ORDER BY $ranking
            """.trimIndent()
        }
    }

}
