package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.repository.support.AbstractJdbcRepository
import org.springframework.stereotype.Repository
import javax.sql.DataSource

@Repository
class StatsJdbcRepository(dataSource: DataSource) : AbstractJdbcRepository(dataSource), StatsRepository {

    override val projectCount: Int
        get() = count("SELECT COUNT(*) FROM PROJECTS")

    override val branchCount: Int
        get() = count("SELECT COUNT(*) FROM BRANCHES")

    override val buildCount: Int
        get() = count("SELECT COUNT(*) FROM BUILDS")

    override val promotionLevelCount: Int
        get() = count("SELECT COUNT(*) FROM PROMOTION_LEVELS")

    override val promotionRunCount: Int
        get() = count("SELECT COUNT(*) FROM PROMOTION_RUNS")

    override val validationStampCount: Int
        get() = count("SELECT COUNT(*) FROM VALIDATION_STAMPS")

    override val validationRunCount: Int
        get() = count("SELECT COUNT(*) FROM VALIDATION_RUNS")

    override val validationRunStatusCount: Int
        get() = count("SELECT COUNT(*) FROM VALIDATION_RUN_STATUSES")

    override val propertyCount: Int
        get() = count("SELECT COUNT(*) FROM PROPERTIES")

    override val eventCount: Int
        get() = count("SELECT COUNT(*) FROM EVENTS")

    private fun count(sql: String): Int =
        jdbcTemplate.queryForObject(sql, Int::class.javaObjectType)!!
}
