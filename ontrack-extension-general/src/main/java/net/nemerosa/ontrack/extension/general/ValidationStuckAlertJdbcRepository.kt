package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.springframework.stereotype.Repository
import java.time.LocalDateTime
import javax.sql.DataSource

@Repository
class ValidationStuckAlertJdbcRepository(
    dataSource: DataSource,
) : AbstractJdbcRepository(dataSource), ValidationStuckAlertRepository {

    override fun getActiveBranchIds(since: LocalDateTime): List<Int> =
        // Times are stored in a sortable format
        @Suppress("SqlResolve")
        namedParameterJdbcTemplate.queryForList(
            """
                SELECT BR.ID
                FROM BRANCHES BR
                INNER JOIN PROJECTS P ON P.ID = BR.PROJECTID
                WHERE NOT BR.DISABLED
                AND NOT P.DISABLED
                AND BR.ID IN (
                    SELECT B.BRANCHID FROM BUILDS B WHERE B.CREATION >= :since
                    UNION
                    SELECT B.BRANCHID
                    FROM VALIDATION_RUN_STATUSES VRS
                    INNER JOIN VALIDATION_RUNS VR ON VR.ID = VRS.VALIDATIONRUNID
                    INNER JOIN BUILDS B ON B.ID = VR.BUILDID
                    WHERE VRS.CREATION >= :since
                    UNION
                    SELECT B.BRANCHID
                    FROM VALIDATION_RUN_STARTS S
                    INNER JOIN BUILDS B ON B.ID = S.BUILD_ID
                    WHERE S.CREATION >= :since
                )
                ORDER BY BR.ID
            """.trimIndent(),
            params("since", Time.store(since)),
            Int::class.java,
        ).filterNotNull()

    override fun getAlerts(buildIds: Collection<Int>): Map<Pair<Int, Int>, ValidationStuckAlert> =
        if (buildIds.isEmpty()) {
            emptyMap()
        } else {
            @Suppress("SqlResolve")
            namedParameterJdbcTemplate.query(
                "SELECT * FROM VALIDATION_STUCK_ALERTS WHERE BUILD_ID IN (:buildIds)",
                params("buildIds", buildIds),
            ) { rs, _ ->
                ValidationStuckAlert(
                    buildId = rs.getInt("BUILD_ID"),
                    validationStampId = rs.getInt("VALIDATION_STAMP_ID"),
                    reason = ValidationExpectationStuckReason.valueOf(rs.getString("REASON")),
                    recordedAt = Time.fromStorage(rs.getString("RECORDED_AT"))!!,
                    notified = rs.getBoolean("NOTIFIED"),
                )
            }.associateBy { it.buildId to it.validationStampId }
        }

    override fun saveAlert(alert: ValidationStuckAlert) {
        @Suppress("SqlResolve")
        namedParameterJdbcTemplate.update(
            """
                INSERT INTO VALIDATION_STUCK_ALERTS (BUILD_ID, VALIDATION_STAMP_ID, REASON, RECORDED_AT, NOTIFIED)
                VALUES (:buildId, :validationStampId, :reason, :recordedAt, :notified)
                ON CONFLICT (BUILD_ID, VALIDATION_STAMP_ID) DO UPDATE
                SET REASON = EXCLUDED.REASON, RECORDED_AT = EXCLUDED.RECORDED_AT, NOTIFIED = EXCLUDED.NOTIFIED
            """.trimIndent(),
            params("buildId", alert.buildId)
                .addValue("validationStampId", alert.validationStampId)
                .addValue("reason", alert.reason.name)
                .addValue("recordedAt", Time.store(alert.recordedAt))
                .addValue("notified", alert.notified),
        )
    }
}
