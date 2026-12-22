package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.model.structure.StatsService
import net.nemerosa.ontrack.repository.StatsRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class StatsServiceImpl(
    private val statsRepository: StatsRepository
) : StatsService {

    override val projectCount: Int get() = statsRepository.projectCount

    override val branchCount: Int get() = statsRepository.branchCount

    override val buildCount: Int get() = statsRepository.buildCount

    override val promotionLevelCount: Int get() = statsRepository.promotionLevelCount

    override val promotionRunCount: Int get() = statsRepository.promotionRunCount

    override val validationStampCount: Int get() = statsRepository.validationStampCount

    override val validationRunCount: Int get() = statsRepository.validationRunCount

    override val validationRunStatusCount: Int get() = statsRepository.validationRunStatusCount

    override val propertyCount: Int get() = statsRepository.propertyCount

    override val eventCount: Int get() = statsRepository.eventCount

}