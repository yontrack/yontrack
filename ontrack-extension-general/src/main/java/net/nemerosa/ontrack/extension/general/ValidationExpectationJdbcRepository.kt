package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.springframework.jdbc.core.RowCallbackHandler
import org.springframework.stereotype.Repository
import javax.sql.DataSource

@Repository
class ValidationExpectationJdbcRepository(
    dataSource: DataSource,
) : AbstractJdbcRepository(dataSource), ValidationExpectationRepository {

    override fun getLatestBuilds(branchId: Int, count: Int): List<ValidationHistoryBuild> =
        namedParameterJdbcTemplate.query(
            "SELECT ID, NAME, CREATION FROM BUILDS WHERE BRANCHID = :branchId ORDER BY ID DESC LIMIT :count",
            params("branchId", branchId).addValue("count", count),
        ) { rs, _ ->
            ValidationHistoryBuild(
                id = rs.getInt("ID"),
                creation = Time.fromStorage(rs.getString("CREATION"))!!,
                name = rs.getString("NAME"),
            )
        }

    override fun getRunTimes(branchId: Int, fromBuildId: Int): Map<Int, Map<Int, ValidationRunTimes>> {
        val index = mutableMapOf<Int, MutableMap<Int, ValidationRunTimes>>()
        // The creation of a run is the one of its first status; times are stored in a sortable format
        @Suppress("SqlResolve")
        namedParameterJdbcTemplate.query(
            """
                SELECT VR.VALIDATIONSTAMPID, VR.BUILDID, MIN(S.CREATED) AS FIRST_RUN, MAX(S.CREATED) AS LAST_RUN
                FROM VALIDATION_RUNS VR
                INNER JOIN BUILDS B ON B.ID = VR.BUILDID
                INNER JOIN LATERAL (
                    SELECT MIN(VRS.CREATION) AS CREATED
                    FROM VALIDATION_RUN_STATUSES VRS
                    WHERE VRS.VALIDATIONRUNID = VR.ID
                ) S ON TRUE
                WHERE B.BRANCHID = :branchId
                AND B.ID >= :fromBuildId
                AND S.CREATED IS NOT NULL
                GROUP BY VR.VALIDATIONSTAMPID, VR.BUILDID
            """.trimIndent(),
            params("branchId", branchId).addValue("fromBuildId", fromBuildId),
            RowCallbackHandler { rs ->
                index.getOrPut(rs.getInt("VALIDATIONSTAMPID")) { mutableMapOf() }[rs.getInt("BUILDID")] =
                    ValidationRunTimes(
                        first = Time.fromStorage(rs.getString("FIRST_RUN"))!!,
                        last = Time.fromStorage(rs.getString("LAST_RUN"))!!,
                    )
            },
        )
        return index
    }
}
