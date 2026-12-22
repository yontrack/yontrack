package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.buildfilter.BuildFilterService
import net.nemerosa.ontrack.model.structure.*
import net.nemerosa.ontrack.repository.CoreBuildFilterInvalidException
import net.nemerosa.ontrack.repository.CoreBuildFilterRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional(readOnly = true)
class BuildBeforeServiceImpl(
    private val propertyService: PropertyService,
    private val buildFilterService: BuildFilterService,
    private val buildDisplayNameService: BuildDisplayNameService,
    private val coreBuildFilterRepository: CoreBuildFilterRepository,
) : BuildBeforeService {

    override fun lastBuildBefore(build: Build, filter: StandardBuildFilterData): BuildBefore {
        if (usesSinceCriteria(filter)) {
            return BuildBefore.error(BuildBeforeService.SINCE_NOT_USABLE)
        }
        val branch = build.branch
        val invalid = buildFilterService.validateBuildFilterProviderData(
            branch,
            buildFilterService.standardFilterProviderData(filter.count).build().provider.type,
            filter.asJson(),
        )
        if (invalid != null) {
            return BuildBefore.error(invalid)
        }
        val match = try {
            coreBuildFilterRepository.lastMatchingBuildBefore(
                branch = branch,
                data = filter,
                beforeBuildId = build.id(),
                displayNameProperty = buildDisplayNameService.displayNameProperty,
            ) { type -> propertyService.getPropertyTypeByName<Any>(type) }
        } catch (ex: CoreBuildFilterInvalidException) {
            return BuildBefore.error(ex.message ?: "This filter is not valid.")
        } ?: return BuildBefore.none()
        return BuildBefore(
            build = match,
            distance = coreBuildFilterRepository.countBuildsAfter(branch, match.id(), build.id()),
            error = null,
        )
    }

    private fun usesSinceCriteria(filter: StandardBuildFilterData) =
        listOf(
            filter.sincePromotionLevel,
            filter.sinceValidationStamp,
            filter.sinceValidationStampStatus,
            filter.sinceProperty,
            filter.sincePropertyValue,
        ).any { !it.isNullOrBlank() }
}
