package net.nemerosa.ontrack.model.structure

/**
 * Collection of statistics about the data.
 */
interface StatsService {

    val projectCount: Int

    val branchCount: Int

    val buildCount: Int

    val promotionLevelCount: Int

    val promotionRunCount: Int

    val validationStampCount: Int

    val validationRunCount: Int

    val validationRunStatusCount: Int

    val propertyCount: Int

    val eventCount: Int

}
