package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.model.structure.ValidationRunStart
import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDateTime
import javax.sql.DataSource

@Repository
class ValidationRunStartJdbcRepository(
    dataSource: DataSource,
) : AbstractJdbcRepository(dataSource), ValidationRunStartRepository {

    override fun saveValidationRunStart(start: ValidationRunStart) {
        namedParameterJdbcTemplate!!.update(
            """
                INSERT INTO VALIDATION_RUN_STARTS (BUILD_ID, VALIDATION_STAMP_ID, CREATION, CREATOR, URL)
                VALUES (:buildId, :validationStampId, :creation, :creator, :url)
                ON CONFLICT (BUILD_ID, VALIDATION_STAMP_ID) DO UPDATE
                SET CREATION = EXCLUDED.CREATION, CREATOR = EXCLUDED.CREATOR, URL = EXCLUDED.URL
            """,
            params("buildId", start.buildId)
                .addValue("validationStampId", start.validationStampId)
                .addValue("creation", dateTimeForDB(start.signature.time))
                .addValue("creator", start.signature.user.name)
                .addValue("url", start.url),
        )
    }

    override fun getValidationRunStarts(buildId: Int): List<ValidationRunStart> =
        namedParameterJdbcTemplate!!.query(
            "SELECT * FROM VALIDATION_RUN_STARTS WHERE BUILD_ID = :buildId ORDER BY VALIDATION_STAMP_ID",
            params("buildId", buildId),
        ) { rs, _ -> toValidationRunStart(rs) }

    override fun getBranchValidationRunStarts(branchId: Int, fromBuildId: Int): List<ValidationRunStart> =
        namedParameterJdbcTemplate!!.query(
            """
                SELECT S.* FROM VALIDATION_RUN_STARTS S
                INNER JOIN BUILDS B ON B.ID = S.BUILD_ID
                WHERE B.BRANCHID = :branchId
                AND B.ID >= :fromBuildId
            """,
            params("branchId", branchId).addValue("fromBuildId", fromBuildId),
        ) { rs, _ -> toValidationRunStart(rs) }

    override fun deleteValidationRunStartNotAfter(buildId: Int, validationStampId: Int, time: LocalDateTime) {
        // Times are stored in a sortable format
        namedParameterJdbcTemplate!!.update(
            """
                DELETE FROM VALIDATION_RUN_STARTS
                WHERE BUILD_ID = :buildId AND VALIDATION_STAMP_ID = :validationStampId AND CREATION <= :time
            """,
            params("buildId", buildId)
                .addValue("validationStampId", validationStampId)
                .addValue("time", dateTimeForDB(time)),
        )
    }

    private fun toValidationRunStart(rs: ResultSet) = ValidationRunStart(
        buildId = rs.getInt("BUILD_ID"),
        validationStampId = rs.getInt("VALIDATION_STAMP_ID"),
        signature = readSignature(rs),
        url = rs.getString("URL"),
    )
}
