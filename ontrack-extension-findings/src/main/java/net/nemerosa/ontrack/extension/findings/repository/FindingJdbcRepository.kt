package net.nemerosa.ontrack.extension.findings.repository

import net.nemerosa.ontrack.extension.findings.model.*
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import net.nemerosa.ontrack.repository.support.readLocalDateTime
import net.nemerosa.ontrack.repository.support.readLocalDateTimeNotNull
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDate
import java.time.LocalDateTime
import javax.sql.DataSource

@Repository
class FindingJdbcRepository(
    dataSource: DataSource,
) : AbstractJdbcRepository(dataSource), FindingRepository {

    // Findings

    override fun insertFinding(finding: Finding): Finding {
        val keyHolder = GeneratedKeyHolder()
        namedParameterJdbcTemplate!!.update(
            """
                INSERT INTO FINDINGS (
                    PROJECT_ID, SCANNER, EXTERNAL_ID, LOCATION, KIND, TITLE, URL,
                    FIRST_SEEN, LAST_SEEN, RESOLVED_AT, MAX_SEVERITY
                ) VALUES (
                    :projectId, :scanner, :externalId, :location, :kind, :title, :url,
                    :firstSeen, :lastSeen, :resolvedAt, :maxSeverity
                )
            """.trimIndent(),
            MapSqlParameterSource(
                findingUpdateParams(finding) + mapOf(
                    "projectId" to finding.projectId,
                    "scanner" to finding.scanner,
                    "externalId" to finding.externalId,
                    "location" to finding.location,
                    "firstSeen" to dateTimeForDB(finding.firstSeen),
                )
            ),
            keyHolder,
            KEYS,
        )
        return finding.copy(id = keyHolder.key!!.toInt())
    }

    override fun updateFinding(finding: Finding) {
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE FINDINGS
                SET KIND = :kind,
                    TITLE = :title,
                    URL = :url,
                    LAST_SEEN = :lastSeen,
                    RESOLVED_AT = :resolvedAt,
                    MAX_SEVERITY = :maxSeverity
                WHERE ID = :id
            """.trimIndent(),
            findingUpdateParams(finding) + mapOf("id" to finding.id)
        )
    }

    private fun findingUpdateParams(finding: Finding): Map<String, Any?> = mapOf(
        "kind" to finding.kind.name,
        "title" to finding.title,
        "url" to finding.url,
        "lastSeen" to dateTimeForDB(finding.lastSeen),
        "resolvedAt" to dateTimeForDB(finding.resolvedAt),
        "maxSeverity" to finding.maxSeverity.name,
    )

    override fun findFindingById(id: Int): Finding? =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM FINDINGS WHERE ID = :id",
            mapOf("id" to id)
        ) { rs, _ -> toFinding(rs) }.firstOrNull()

    override fun findFindingsByIds(ids: Collection<Int>): List<Finding> =
        if (ids.isEmpty()) {
            emptyList()
        } else {
            namedParameterJdbcTemplate!!.query(
                "SELECT * FROM FINDINGS WHERE ID IN (:ids) ORDER BY ID",
                mapOf("ids" to ids)
            ) { rs, _ -> toFinding(rs) }
        }

    override fun findFindingByKey(projectId: Int, scanner: String, externalId: String, location: String): Finding? =
        namedParameterJdbcTemplate!!.query(
            """
                SELECT * FROM FINDINGS
                WHERE PROJECT_ID = :projectId
                AND SCANNER = :scanner
                AND EXTERNAL_ID = :externalId
                AND LOCATION = :location
            """.trimIndent(),
            mapOf(
                "projectId" to projectId,
                "scanner" to scanner,
                "externalId" to externalId,
                "location" to location,
            )
        ) { rs, _ -> toFinding(rs) }.firstOrNull()

    override fun findFindingsByProject(projectId: Int): List<Finding> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM FINDINGS WHERE PROJECT_ID = :projectId ORDER BY ID",
            mapOf("projectId" to projectId)
        ) { rs, _ -> toFinding(rs) }

    override fun findFindingsByProjectAndScanner(projectId: Int, scanner: String): List<Finding> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM FINDINGS WHERE PROJECT_ID = :projectId AND SCANNER = :scanner ORDER BY ID",
            mapOf("projectId" to projectId, "scanner" to scanner)
        ) { rs, _ -> toFinding(rs) }

    override fun findFindingsByExternalId(externalId: String, projectIds: Collection<Int>?): List<Finding> =
        when {
            projectIds == null -> namedParameterJdbcTemplate!!.query(
                "SELECT * FROM FINDINGS WHERE EXTERNAL_ID = :externalId ORDER BY ID",
                mapOf("externalId" to externalId)
            ) { rs, _ -> toFinding(rs) }

            projectIds.isEmpty() -> emptyList()

            else -> namedParameterJdbcTemplate!!.query(
                "SELECT * FROM FINDINGS WHERE EXTERNAL_ID = :externalId AND PROJECT_ID IN (:projectIds) ORDER BY ID",
                mapOf("externalId" to externalId, "projectIds" to projectIds.distinct())
            ) { rs, _ -> toFinding(rs) }
        }

    override fun findProjectIdsByExternalIdContaining(text: String): List<Int> =
        namedParameterJdbcTemplate!!.query(
            "SELECT DISTINCT PROJECT_ID FROM FINDINGS WHERE EXTERNAL_ID ILIKE :pattern ESCAPE '\\'",
            mapOf("pattern" to "%${likeEscape(text)}%"),
        ) { rs, _ -> rs.getInt("PROJECT_ID") }

    override fun findRankedFindings(
        countingBranchIds: Map<Int, Set<Int>>,
        date: LocalDate,
        size: Int,
    ): List<RankedFinding> {
        // Without any branch which counts, no finding is open
        if (countingBranchIds.values.all { it.isEmpty() }) return emptyList()
        return rankFindings(countingBranchIds, text = null, date = date, size = size)
    }

    override fun findSearchedFindings(
        countingBranchIds: Map<Int, Set<Int>>,
        text: String,
        date: LocalDate,
        size: Int,
    ): List<RankedFinding> =
        if (countingBranchIds.isEmpty() || text.isBlank()) {
            emptyList()
        } else {
            rankFindings(countingBranchIds, text = text, date = date, size = size)
        }

    /**
     * The external IDs of the findings of some projects, ranked by the number of these projects in
     * which they are open, then by severity, then by external ID.
     *
     * @param text `null` for the findings open in at least one of the projects, else the text the
     * external IDs of the findings contain, ignoring case, whatever their state
     */
    private fun rankFindings(
        countingBranchIds: Map<Int, Set<Int>>,
        text: String?,
        date: LocalDate,
        size: Int,
    ): List<RankedFinding> {
        if (size <= 0) return emptyList()
        // No branch ID is -1: a project without any branch which counts has none of its findings
        // open or accepted. Its findings exposed on its other branches have no state; the ones
        // without any exposure left are still found, resolved
        val branchIds = countingBranchIds.values.flatten().distinct().ifEmpty { listOf(-1) }
        val searched = if (text != null) "AND F.EXTERNAL_ID ILIKE :pattern ESCAPE '\\'" else ""
        val ranked = if (text != null) "" else "HAVING COUNT(*) FILTER (WHERE STATE_RANK = $STATE_OPEN) > 0"
        // State of each finding on the branches which count, as FindingState rolls it up: open as soon
        // as one of its exposures is, else accepted as soon as one is, else resolved, including
        // when it has no exposure left at all. A finding exposed only on branches which do not
        // count has no state, and is left out. Then each project counted once per external ID, by
        // its most exposed finding.
        return namedParameterJdbcTemplate!!.query(
            """
                WITH FINDING_STATES AS (
                    SELECT F.ID, F.PROJECT_ID, F.EXTERNAL_ID, F.TITLE, F.FIRST_SEEN, F.LAST_SEEN,
                           $SEVERITY_RANK AS SEVERITY_RANK,
                           CASE
                               WHEN BOOL_OR(E.RESOLVED_AT IS NULL AND NOT ($ACCEPTANCE_HOLDS)) THEN $STATE_OPEN
                               WHEN BOOL_OR(E.RESOLVED_AT IS NULL AND ($ACCEPTANCE_HOLDS)) THEN $STATE_ACCEPTED
                               ELSE $STATE_RESOLVED
                           END AS STATE_RANK
                    FROM FINDINGS F
                    LEFT JOIN FINDING_EXPOSURES E ON E.FINDING_ID = F.ID AND E.BRANCH_ID IN (:branchIds)
                    WHERE F.PROJECT_ID IN (:projectIds) $searched
                    AND NOT $EXPOSED_ONLY_ON_BRANCHES_NOT_COUNTING
                    GROUP BY F.ID
                ),
                PROJECT_STATES AS (
                    SELECT EXTERNAL_ID, PROJECT_ID, MIN(STATE_RANK) AS STATE_RANK
                    FROM FINDING_STATES
                    GROUP BY EXTERNAL_ID, PROJECT_ID
                ),
                RANKS AS (
                    SELECT EXTERNAL_ID,
                           COUNT(*) FILTER (WHERE STATE_RANK = $STATE_OPEN) AS OPEN_PROJECTS,
                           COUNT(*) FILTER (WHERE STATE_RANK = $STATE_ACCEPTED) AS ACCEPTED_PROJECTS,
                           COUNT(*) FILTER (WHERE STATE_RANK = $STATE_RESOLVED) AS RESOLVED_PROJECTS
                    FROM PROJECT_STATES
                    GROUP BY EXTERNAL_ID
                    $ranked
                ),
                DETAILS AS (
                    SELECT EXTERNAL_ID,
                           MIN(SEVERITY_RANK) AS SEVERITY_RANK,
                           MIN(FIRST_SEEN) AS FIRST_SEEN,
                           (ARRAY_AGG(TITLE ORDER BY STATE_RANK, SEVERITY_RANK, LAST_SEEN DESC, ID))[1] AS TITLE
                    FROM FINDING_STATES
                    WHERE EXTERNAL_ID IN (SELECT EXTERNAL_ID FROM RANKS)
                    GROUP BY EXTERNAL_ID
                )
                SELECT R.EXTERNAL_ID, R.OPEN_PROJECTS, R.ACCEPTED_PROJECTS, R.RESOLVED_PROJECTS,
                       D.SEVERITY_RANK, D.FIRST_SEEN, D.TITLE
                FROM RANKS R
                INNER JOIN DETAILS D ON D.EXTERNAL_ID = R.EXTERNAL_ID
                ORDER BY R.OPEN_PROJECTS DESC, D.SEVERITY_RANK, R.EXTERNAL_ID
                LIMIT :size
            """.trimIndent(),
            MapSqlParameterSource()
                .addValue("projectIds", countingBranchIds.keys)
                .addValue("branchIds", branchIds)
                .addValue("date", date, java.sql.Types.DATE)
                .addValue("size", size)
                .addValue("pattern", text?.let { "%${likeEscape(it)}%" })
        ) { rs, _ ->
            RankedFinding(
                externalId = rs.getString("EXTERNAL_ID"),
                title = rs.getString("TITLE"),
                severity = FindingSeverity.entries[rs.getInt("SEVERITY_RANK")],
                openProjects = rs.getInt("OPEN_PROJECTS"),
                acceptedProjects = rs.getInt("ACCEPTED_PROJECTS"),
                resolvedProjects = rs.getInt("RESOLVED_PROJECTS"),
                firstSeen = rs.readLocalDateTimeNotNull("FIRST_SEEN"),
            )
        }
    }

    override fun forEachFinding(code: (Finding) -> Unit) {
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM FINDINGS ORDER BY ID",
            emptyMap<String, Any>()
        ) { rs ->
            code(toFinding(rs))
        }
    }

    private fun toFinding(rs: ResultSet) = Finding(
        id = rs.getInt("ID"),
        projectId = rs.getInt("PROJECT_ID"),
        scanner = rs.getString("SCANNER"),
        externalId = rs.getString("EXTERNAL_ID"),
        location = rs.getString("LOCATION"),
        kind = FindingKind.valueOf(rs.getString("KIND")),
        title = rs.getString("TITLE"),
        url = rs.getString("URL"),
        firstSeen = rs.readLocalDateTimeNotNull("FIRST_SEEN"),
        lastSeen = rs.readLocalDateTimeNotNull("LAST_SEEN"),
        resolvedAt = rs.readLocalDateTime("RESOLVED_AT"),
        maxSeverity = FindingSeverity.valueOf(rs.getString("MAX_SEVERITY")),
    )

    // Observations

    override fun insertObservations(observations: List<FindingObservation>) {
        if (observations.isEmpty()) return
        namedParameterJdbcTemplate!!.batchUpdate(
            """
                INSERT INTO FINDING_OBSERVATIONS (
                    FINDING_ID, VALIDATION_RUN_ID, OBSERVED_AT, SEVERITY, RAW_SEVERITY,
                    INSTALLED_VERSION, FIXED_VERSION,
                    ACCEPTED, ACCEPTANCE_STATEMENT, ACCEPTANCE_EXPIRES_AT, ACCEPTANCE_SOURCE,
                    COMPONENT
                ) VALUES (
                    :findingId, :validationRunId, :observedAt, :severity, :rawSeverity,
                    :installedVersion, :fixedVersion,
                    :accepted, :acceptanceStatement, :acceptanceExpiresAt, :acceptanceSource,
                    :component
                )
            """.trimIndent(),
            observations.map { observation ->
                MapSqlParameterSource()
                    .addValue("findingId", observation.findingId)
                    .addValue("validationRunId", observation.validationRunId)
                    .addValue("observedAt", dateTimeForDB(observation.time))
                    .addValue("severity", observation.severity.name)
                    .addValue("rawSeverity", observation.rawSeverity)
                    .addValue("installedVersion", observation.installedVersion)
                    .addValue("fixedVersion", observation.fixedVersion)
                    .addValue("accepted", observation.acceptance != null)
                    .addValue("acceptanceStatement", observation.acceptance?.statement)
                    .addValue("acceptanceExpiresAt", observation.acceptance?.expiresAt, java.sql.Types.DATE)
                    .addValue("acceptanceSource", observation.acceptance?.source)
                    .addValue("component", observation.component)
            }.toTypedArray()
        )
    }

    override fun findObservationsByFinding(findingId: Int): List<FindingObservation> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM FINDING_OBSERVATIONS WHERE FINDING_ID = :findingId ORDER BY OBSERVED_AT DESC, ID DESC",
            mapOf("findingId" to findingId)
        ) { rs, _ -> toObservation(rs) }

    override fun findObservationsByValidationRun(validationRunId: Int): List<FindingObservation> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM FINDING_OBSERVATIONS WHERE VALIDATION_RUN_ID = :validationRunId ORDER BY ID",
            mapOf("validationRunId" to validationRunId)
        ) { rs, _ -> toObservation(rs) }

    override fun findObservationsByValidationRuns(validationRunIds: Collection<Int>): List<FindingObservation> =
        if (validationRunIds.isEmpty()) {
            emptyList()
        } else {
            namedParameterJdbcTemplate!!.query(
                "SELECT * FROM FINDING_OBSERVATIONS WHERE VALIDATION_RUN_ID IN (:validationRunIds) ORDER BY ID",
                mapOf("validationRunIds" to validationRunIds)
            ) { rs, _ -> toObservation(rs) }
        }

    // Components

    override fun findComponentsByFindings(
        findingIds: Collection<Int>,
        excludedBranchIds: Collection<Int>,
    ): Map<Int, List<String>> =
        if (findingIds.isEmpty()) {
            emptyMap()
        } else {
            groupComponents(
                namedParameterJdbcTemplate!!.query(
                    """
                        SELECT DISTINCT O.FINDING_ID, O.COMPONENT
                        FROM FINDING_OBSERVATIONS O
                        ${excludedBranchesJoin(excludedBranchIds)}
                        WHERE O.FINDING_ID IN (:findingIds)
                        AND O.COMPONENT IS NOT NULL
                        ${excludedBranchesCondition(excludedBranchIds)}
                    """.trimIndent(),
                    MapSqlParameterSource()
                        .addValue("findingIds", findingIds)
                        .addValue("excludedBranchIds", excludedBranchIds)
                ) { rs, _ -> rs.getInt("FINDING_ID") to rs.getString("COMPONENT") }
            )
        }

    override fun findComponentsByProject(
        projectId: Int,
        excludedBranchIds: Collection<Int>,
    ): Map<Int, List<String>> =
        groupComponents(
            namedParameterJdbcTemplate!!.query(
                """
                    SELECT DISTINCT O.FINDING_ID, O.COMPONENT
                    FROM FINDING_OBSERVATIONS O
                    INNER JOIN FINDINGS F ON F.ID = O.FINDING_ID
                    ${excludedBranchesJoin(excludedBranchIds)}
                    WHERE F.PROJECT_ID = :projectId
                    AND O.COMPONENT IS NOT NULL
                    ${excludedBranchesCondition(excludedBranchIds)}
                """.trimIndent(),
                MapSqlParameterSource()
                    .addValue("projectId", projectId)
                    .addValue("excludedBranchIds", excludedBranchIds)
            ) { rs, _ -> rs.getInt("FINDING_ID") to rs.getString("COMPONENT") }
        )

    /**
     * Joins of the observations to their branch, only when some branches are excluded
     */
    private fun excludedBranchesJoin(excludedBranchIds: Collection<Int>) =
        if (excludedBranchIds.isEmpty()) {
            ""
        } else {
            "INNER JOIN VALIDATION_RUNS R ON R.ID = O.VALIDATION_RUN_ID INNER JOIN VALIDATION_STAMPS S ON S.ID = R.VALIDATIONSTAMPID"
        }

    private fun excludedBranchesCondition(excludedBranchIds: Collection<Int>) =
        if (excludedBranchIds.isEmpty()) "" else "AND S.BRANCHID NOT IN (:excludedBranchIds)"

    private fun groupComponents(rows: List<Pair<Int, String>>): Map<Int, List<String>> =
        rows.groupBy({ it.first }, { it.second }).mapValues { (_, components) -> components.sorted() }

    override fun findLatestComponentsByFindings(findingIds: Collection<Int>): List<LaneComponent> =
        if (findingIds.isEmpty()) {
            emptyList()
        } else {
            namedParameterJdbcTemplate!!.query(
                """
                    SELECT DISTINCT ON (O.FINDING_ID, S.BRANCHID, R.VALIDATIONSTAMPID)
                           O.FINDING_ID, S.BRANCHID, R.VALIDATIONSTAMPID, O.COMPONENT
                    FROM FINDING_OBSERVATIONS O
                    INNER JOIN VALIDATION_RUNS R ON R.ID = O.VALIDATION_RUN_ID
                    INNER JOIN VALIDATION_STAMPS S ON S.ID = R.VALIDATIONSTAMPID
                    WHERE O.FINDING_ID IN (:findingIds)
                    ORDER BY O.FINDING_ID, S.BRANCHID, R.VALIDATIONSTAMPID, O.OBSERVED_AT DESC, O.ID DESC
                """.trimIndent(),
                mapOf("findingIds" to findingIds)
            ) { rs, _ ->
                LaneComponent(
                    findingId = rs.getInt("FINDING_ID"),
                    branchId = rs.getInt("BRANCHID"),
                    validationStampId = rs.getInt("VALIDATIONSTAMPID"),
                    component = rs.getString("COMPONENT"),
                )
            }
        }

    override fun findLatestScanRuns(buildId: Int, dataTypeId: String): List<ScanRun> =
        namedParameterJdbcTemplate!!.query(
            """
                SELECT DISTINCT ON (R.VALIDATIONSTAMPID) R.VALIDATIONSTAMPID, R.BUILDID, R.ID,
                       RD.DATA ->> 'kind' AS KIND
                FROM VALIDATION_RUNS R
                INNER JOIN VALIDATION_STAMPS S ON S.ID = R.VALIDATIONSTAMPID
                LEFT JOIN VALIDATION_RUN_DATA RD ON RD.VALIDATION_RUN = R.ID AND RD.DATA_TYPE_ID = :dataTypeId
                WHERE R.BUILDID = :buildId
                AND (
                    S.DATA_TYPE_ID = :dataTypeId
                    OR EXISTS (
                        SELECT 1
                        FROM VALIDATION_RUNS R2
                        INNER JOIN VALIDATION_RUN_DATA D ON D.VALIDATION_RUN = R2.ID
                        WHERE R2.BUILDID = R.BUILDID
                        AND R2.VALIDATIONSTAMPID = R.VALIDATIONSTAMPID
                        AND D.DATA_TYPE_ID = :dataTypeId
                    )
                )
                ORDER BY R.VALIDATIONSTAMPID, R.ID DESC
            """.trimIndent(),
            mapOf("buildId" to buildId, "dataTypeId" to dataTypeId)
        ) { rs, _ -> toScanRun(rs) }

    override fun findPreviousScanRuns(
        buildId: Int,
        validationStampIds: Collection<Int>,
        dataTypeId: String,
    ): List<ScanRun> =
        if (validationStampIds.isEmpty()) {
            emptyList()
        } else {
            namedParameterJdbcTemplate!!.query(
                """
                    SELECT S.ID AS VALIDATIONSTAMPID, P.BUILDID, P.ID, P.KIND
                    FROM VALIDATION_STAMPS S
                    CROSS JOIN LATERAL (
                        SELECT R.BUILDID, R.ID, RD.DATA ->> 'kind' AS KIND
                        FROM VALIDATION_RUNS R
                        INNER JOIN VALIDATION_RUN_DATA RD ON RD.VALIDATION_RUN = R.ID AND RD.DATA_TYPE_ID = :dataTypeId
                        WHERE R.VALIDATIONSTAMPID = S.ID
                        AND R.BUILDID < :buildId
                        ORDER BY R.BUILDID DESC, R.ID DESC
                        LIMIT 1
                    ) P
                    WHERE S.ID IN (:validationStampIds)
                """.trimIndent(),
                mapOf("buildId" to buildId, "validationStampIds" to validationStampIds, "dataTypeId" to dataTypeId)
            ) { rs, _ -> toScanRun(rs) }
        }

    private fun toScanRun(rs: ResultSet) = ScanRun(
        validationStampId = rs.getInt("VALIDATIONSTAMPID"),
        buildId = rs.getInt("BUILDID"),
        validationRunId = rs.getInt("ID"),
        kind = rs.getString("KIND")?.let { kind -> FindingKind.entries.firstOrNull { it.name == kind } },
    )

    override fun findObservationSightingsByFinding(findingId: Int): List<FindingObservationSighting> =
        namedParameterJdbcTemplate!!.query(
            """
                SELECT O.*, S.BRANCHID, R.VALIDATIONSTAMPID
                FROM FINDING_OBSERVATIONS O
                INNER JOIN VALIDATION_RUNS R ON R.ID = O.VALIDATION_RUN_ID
                INNER JOIN VALIDATION_STAMPS S ON S.ID = R.VALIDATIONSTAMPID
                WHERE O.FINDING_ID = :findingId
                ORDER BY O.OBSERVED_AT DESC, O.ID DESC
            """.trimIndent(),
            mapOf("findingId" to findingId)
        ) { rs, _ ->
            FindingObservationSighting(
                observation = toObservation(rs),
                branchId = rs.getInt("BRANCHID"),
                validationStampId = rs.getInt("VALIDATIONSTAMPID"),
            )
        }

    override fun findLatestSeverities(validationStampId: Int, findingIds: Collection<Int>): Map<Int, FindingSeverity> =
        if (findingIds.isEmpty()) {
            emptyMap()
        } else {
            namedParameterJdbcTemplate!!.query(
                """
                    SELECT DISTINCT ON (O.FINDING_ID) O.FINDING_ID, O.SEVERITY
                    FROM FINDING_OBSERVATIONS O
                    INNER JOIN VALIDATION_RUNS R ON R.ID = O.VALIDATION_RUN_ID
                    WHERE R.VALIDATIONSTAMPID = :validationStampId
                    AND O.FINDING_ID IN (:findingIds)
                    ORDER BY O.FINDING_ID, O.OBSERVED_AT DESC, O.ID DESC
                """.trimIndent(),
                mapOf("validationStampId" to validationStampId, "findingIds" to findingIds)
            ) { rs, _ -> rs.getInt("FINDING_ID") to FindingSeverity.valueOf(rs.getString("SEVERITY")) }
                .toMap()
        }

    override fun findLatestObservationsByFindings(
        findingIds: Collection<Int>,
        excludedBranchIds: Collection<Int>,
    ): Map<Int, FindingObservation> =
        if (findingIds.isEmpty()) {
            emptyMap()
        } else {
            namedParameterJdbcTemplate!!.query(
                """
                    SELECT DISTINCT ON (O.FINDING_ID) O.*
                    FROM FINDING_OBSERVATIONS O
                    INNER JOIN VALIDATION_RUNS R ON R.ID = O.VALIDATION_RUN_ID
                    INNER JOIN VALIDATION_STAMPS S ON S.ID = R.VALIDATIONSTAMPID
                    WHERE O.FINDING_ID IN (:findingIds)
                    ${if (excludedBranchIds.isEmpty()) "" else "AND S.BRANCHID NOT IN (:excludedBranchIds)"}
                    ORDER BY O.FINDING_ID, O.OBSERVED_AT DESC, O.ID DESC
                """.trimIndent(),
                MapSqlParameterSource()
                    .addValue("findingIds", findingIds)
                    .addValue("excludedBranchIds", excludedBranchIds)
            ) { rs, _ -> toObservation(rs) }
                .associateBy { it.findingId }
        }

    private fun toObservation(rs: ResultSet) = FindingObservation(
        findingId = rs.getInt("FINDING_ID"),
        validationRunId = rs.getInt("VALIDATION_RUN_ID"),
        time = rs.readLocalDateTimeNotNull("OBSERVED_AT"),
        severity = FindingSeverity.valueOf(rs.getString("SEVERITY")),
        rawSeverity = rs.getString("RAW_SEVERITY"),
        installedVersion = rs.getString("INSTALLED_VERSION"),
        fixedVersion = rs.getString("FIXED_VERSION"),
        acceptance = if (rs.getBoolean("ACCEPTED")) {
            FindingAcceptance(
                statement = rs.getString("ACCEPTANCE_STATEMENT"),
                expiresAt = rs.getObject("ACCEPTANCE_EXPIRES_AT", LocalDate::class.java),
                source = rs.getString("ACCEPTANCE_SOURCE"),
            )
        } else {
            null
        },
        component = rs.getString("COMPONENT"),
    )

    // Exposure

    override fun saveExposures(exposures: List<FindingExposure>) {
        if (exposures.isEmpty()) return
        namedParameterJdbcTemplate!!.batchUpdate(
            """
                INSERT INTO FINDING_EXPOSURES (
                    FINDING_ID, BRANCH_ID, VALIDATION_STAMP_ID, SINCE,
                    ACCEPTED, ACCEPTANCE_EXPIRES_AT, RESOLVED_AT, RESOLUTION_REASON
                ) VALUES (
                    :findingId, :branchId, :validationStampId, :since,
                    :accepted, :acceptanceExpiresAt, :resolvedAt, :resolutionReason
                )
                ON CONFLICT (FINDING_ID, BRANCH_ID, VALIDATION_STAMP_ID) DO UPDATE
                SET SINCE = EXCLUDED.SINCE,
                    ACCEPTED = EXCLUDED.ACCEPTED,
                    ACCEPTANCE_EXPIRES_AT = EXCLUDED.ACCEPTANCE_EXPIRES_AT,
                    RESOLVED_AT = EXCLUDED.RESOLVED_AT,
                    RESOLUTION_REASON = EXCLUDED.RESOLUTION_REASON
            """.trimIndent(),
            exposures.map { exposure ->
                MapSqlParameterSource()
                    .addValue("findingId", exposure.findingId)
                    .addValue("branchId", exposure.branchId)
                    .addValue("validationStampId", exposure.validationStampId)
                    .addValue("since", dateTimeForDB(exposure.since))
                    .addValue("accepted", exposure.accepted)
                    .addValue("acceptanceExpiresAt", exposure.acceptanceExpiresAt, java.sql.Types.DATE)
                    .addValue("resolvedAt", dateTimeForDB(exposure.resolvedAt))
                    .addValue("resolutionReason", exposure.resolutionReason?.name)
            }.toTypedArray()
        )
    }

    override fun findExposuresByFinding(findingId: Int): List<FindingExposure> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM FINDING_EXPOSURES WHERE FINDING_ID = :findingId ORDER BY ID",
            mapOf("findingId" to findingId)
        ) { rs, _ -> toExposure(rs) }

    override fun findExposuresByFindings(findingIds: Collection<Int>): List<FindingExposure> =
        if (findingIds.isEmpty()) {
            emptyList()
        } else {
            namedParameterJdbcTemplate!!.query(
                "SELECT * FROM FINDING_EXPOSURES WHERE FINDING_ID IN (:findingIds) ORDER BY ID",
                mapOf("findingIds" to findingIds)
            ) { rs, _ -> toExposure(rs) }
        }

    override fun findExposuresByBranch(branchId: Int): List<FindingExposure> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM FINDING_EXPOSURES WHERE BRANCH_ID = :branchId ORDER BY ID",
            mapOf("branchId" to branchId)
        ) { rs, _ -> toExposure(rs) }

    override fun findExposuresByBranchAndStamp(branchId: Int, validationStampId: Int): List<FindingExposure> =
        namedParameterJdbcTemplate!!.query(
            """
                SELECT * FROM FINDING_EXPOSURES
                WHERE BRANCH_ID = :branchId
                AND VALIDATION_STAMP_ID = :validationStampId
                ORDER BY ID
            """.trimIndent(),
            mapOf("branchId" to branchId, "validationStampId" to validationStampId)
        ) { rs, _ -> toExposure(rs) }

    private fun toExposure(rs: ResultSet) = FindingExposure(
        findingId = rs.getInt("FINDING_ID"),
        branchId = rs.getInt("BRANCH_ID"),
        validationStampId = rs.getInt("VALIDATION_STAMP_ID"),
        since = rs.readLocalDateTimeNotNull("SINCE"),
        accepted = rs.getBoolean("ACCEPTED"),
        acceptanceExpiresAt = rs.getObject("ACCEPTANCE_EXPIRES_AT", LocalDate::class.java),
        resolvedAt = rs.readLocalDateTime("RESOLVED_AT"),
        resolutionReason = rs.getString("RESOLUTION_REASON")?.let { FindingResolutionReason.valueOf(it) },
    )

    // Exposure periods

    override fun openExposurePeriods(periods: List<FindingExposurePeriod>) {
        if (periods.isEmpty()) return
        namedParameterJdbcTemplate!!.batchUpdate(
            """
                INSERT INTO FINDING_EXPOSURE_PERIODS (
                    FINDING_ID, BRANCH_ID, VALIDATION_STAMP_ID,
                    STARTED_AT, STARTED_BY_VALIDATION_RUN_ID, STARTED_IN_BUILD,
                    ENDED_AT, ENDED_BY_VALIDATION_RUN_ID, ENDED_IN_BUILD, RESOLUTION_REASON
                ) VALUES (
                    :findingId, :branchId, :validationStampId,
                    :startedAt, :startedBy, :startedInBuild,
                    :endedAt, :endedBy, :endedInBuild, :resolutionReason
                )
            """.trimIndent(),
            periods.map { period ->
                MapSqlParameterSource()
                    .addValue("findingId", period.findingId)
                    .addValue("branchId", period.branchId)
                    .addValue("validationStampId", period.validationStampId)
                    .addValue("startedAt", dateTimeForDB(period.startedAt))
                    .addValue("startedBy", period.startedByValidationRunId, java.sql.Types.INTEGER)
                    .addValue("startedInBuild", period.startedInBuild)
                    .addValue("endedAt", dateTimeForDB(period.endedAt))
                    .addValue("endedBy", period.endedByValidationRunId, java.sql.Types.INTEGER)
                    .addValue("endedInBuild", period.endedInBuild)
                    .addValue("resolutionReason", period.resolutionReason?.name)
            }.toTypedArray()
        )
    }

    override fun closeExposurePeriods(
        branchId: Int,
        validationStampId: Int,
        findingIds: Collection<Int>,
        endedAt: LocalDateTime,
        endedByValidationRunId: Int,
        endedInBuild: String,
        resolutionReason: FindingResolutionReason,
    ) {
        if (findingIds.isEmpty()) return
        namedParameterJdbcTemplate!!.update(
            """
                UPDATE FINDING_EXPOSURE_PERIODS
                SET ENDED_AT = :endedAt,
                    ENDED_BY_VALIDATION_RUN_ID = :endedBy,
                    ENDED_IN_BUILD = :endedInBuild,
                    RESOLUTION_REASON = :resolutionReason
                WHERE BRANCH_ID = :branchId
                AND VALIDATION_STAMP_ID = :validationStampId
                AND FINDING_ID IN (:findingIds)
                AND ENDED_AT IS NULL
            """.trimIndent(),
            mapOf(
                "endedAt" to dateTimeForDB(endedAt),
                "endedBy" to endedByValidationRunId,
                "endedInBuild" to endedInBuild,
                "resolutionReason" to resolutionReason.name,
                "branchId" to branchId,
                "validationStampId" to validationStampId,
                "findingIds" to findingIds,
            )
        )
    }

    override fun findExposurePeriodsByFinding(findingId: Int): List<FindingExposurePeriod> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM FINDING_EXPOSURE_PERIODS WHERE FINDING_ID = :findingId ORDER BY STARTED_AT, ID",
            mapOf("findingId" to findingId)
        ) { rs, _ -> toExposurePeriod(rs) }

    override fun findExposurePeriodsByFindings(findingIds: Collection<Int>): List<FindingExposurePeriod> =
        if (findingIds.isEmpty()) {
            emptyList()
        } else {
            namedParameterJdbcTemplate!!.query(
                """
                    SELECT * FROM FINDING_EXPOSURE_PERIODS
                    WHERE FINDING_ID IN (:findingIds)
                    ORDER BY FINDING_ID, STARTED_AT, ID
                """.trimIndent(),
                mapOf("findingIds" to findingIds)
            ) { rs, _ -> toExposurePeriod(rs) }
        }

    private fun toExposurePeriod(rs: ResultSet) = FindingExposurePeriod(
        id = rs.getInt("ID"),
        findingId = rs.getInt("FINDING_ID"),
        branchId = rs.getInt("BRANCH_ID"),
        validationStampId = rs.getInt("VALIDATION_STAMP_ID"),
        startedAt = rs.readLocalDateTimeNotNull("STARTED_AT"),
        startedByValidationRunId = rs.getObject("STARTED_BY_VALIDATION_RUN_ID", Integer::class.java)?.toInt(),
        startedInBuild = rs.getString("STARTED_IN_BUILD"),
        endedAt = rs.readLocalDateTime("ENDED_AT"),
        endedByValidationRunId = rs.getObject("ENDED_BY_VALIDATION_RUN_ID", Integer::class.java)?.toInt(),
        endedInBuild = rs.getString("ENDED_IN_BUILD"),
        resolutionReason = rs.getString("RESOLUTION_REASON")?.let { FindingResolutionReason.valueOf(it) },
    )

    companion object {

        /**
         * A text matching itself in a LIKE pattern escaped by a backslash.
         */
        private fun likeEscape(text: String): String =
            text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

        /**
         * Rank of the maximum severity of a finding, its index in [FindingSeverity]: the most
         * severe first.
         */
        private val SEVERITY_RANK: String = FindingSeverity.entries.joinToString(
            separator = " ",
            prefix = "CASE F.MAX_SEVERITY ",
            postfix = " END",
        ) { "WHEN '${it.name}' THEN ${it.ordinal}" }

        /**
         * Whether the acceptance of an exposure holds on the `:date`, as [FindingExposure.stateOn] says.
         */
        private const val ACCEPTANCE_HOLDS =
            "E.ACCEPTED AND (E.ACCEPTANCE_EXPIRES_AT IS NULL OR E.ACCEPTANCE_EXPIRES_AT >= :date)"

        /**
         * Whether a finding is exposed on branches which do not count only — outside the branch
         * model, or disabled — `:branchIds` being the branches which count: it has no state, see
         * [FindingStateService][net.nemerosa.ontrack.extension.findings.state.FindingStateService].
         */
        private const val EXPOSED_ONLY_ON_BRANCHES_NOT_COUNTING = """(
            EXISTS (SELECT 1 FROM FINDING_EXPOSURES X WHERE X.FINDING_ID = F.ID)
            AND NOT EXISTS (
                SELECT 1 FROM FINDING_EXPOSURES X
                WHERE X.FINDING_ID = F.ID AND X.BRANCH_ID IN (:branchIds)
            )
        )"""

        /**
         * Ranks of the states of a finding, the most exposed first.
         */
        private const val STATE_OPEN = 0
        private const val STATE_ACCEPTED = 1
        private const val STATE_RESOLVED = 2
    }
}
