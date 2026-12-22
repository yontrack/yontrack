package net.nemerosa.ontrack.boot.ui

import jakarta.validation.Valid
import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.*
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/rest/structure")
class PromotionRunController(
    private val structureService: StructureService,
    private val propertyService: PropertyService,
    private val securityService: SecurityService,
) {

    @RequestMapping(value = ["builds/{buildId}/promotionRun"], method = [RequestMethod.GET])
    fun getPromotionRuns(@PathVariable buildId: ID): List<PromotionRun> =
        structureService.getPromotionRunsForBuild(buildId)

    @RequestMapping(value = ["builds/{buildId}/promotionRun/last"], method = [RequestMethod.GET])
    fun getLastPromotionRuns(@PathVariable buildId: ID): List<PromotionRun> =
        structureService.getLastPromotionRunsForBuild(buildId)

    @RequestMapping(value = ["builds/{buildId}/promotionRun/{promotionLevelId}"], method = [RequestMethod.GET])
    fun getPromotionRunsForBuildAndPromotionLevel(
        @PathVariable buildId: ID,
        @PathVariable promotionLevelId: ID,
    ): List<PromotionRun> =
        structureService.getPromotionRunsForBuildAndPromotionLevel(
            structureService.getBuild(buildId),
            structureService.getPromotionLevel(promotionLevelId)
        )

    @RequestMapping(value = ["builds/{buildId}/promotionRun/create"], method = [RequestMethod.POST])
    @ResponseStatus(HttpStatus.CREATED)
    fun newPromotionRun(
        @PathVariable buildId: ID,
        @RequestBody @Valid promotionRunRequest: PromotionRunRequest,
    ): ResponseEntity<PromotionRun> {
        // Gets the build
        val build = structureService.getBuild(buildId)
        // Gets the promotion level
        val promotionLevel = getPromotionLevel(
            build.branch,
            promotionRunRequest.promotionLevelId,
            promotionRunRequest.promotionLevelName
        ).body!!
        // Promotion run to create
        var promotionRun = PromotionRun.of(
            build,
            promotionLevel,
            securityService.currentSignature.withTime(promotionRunRequest.dateTime),
            promotionRunRequest.description ?: ""
        )
        // Creation
        promotionRun = structureService.newPromotionRun(promotionRun)
        // Saves the properties
        for (propertyCreationRequest in promotionRunRequest.properties) {
            propertyService.editProperty(
                promotionRun,
                propertyCreationRequest.propertyTypeName,
                propertyCreationRequest.propertyData
            )
        }
        // OK
        return ResponseEntity.ok(promotionRun)
    }

    @RequestMapping(value = ["promotionRuns/{promotionRunId}"], method = [RequestMethod.GET])
    fun getPromotionRun(@PathVariable promotionRunId: ID): ResponseEntity<PromotionRun> =
        ResponseEntity.ok(structureService.getPromotionRun(promotionRunId))

    @RequestMapping(value = ["promotionRuns/{promotionRunId}"], method = [RequestMethod.DELETE])
    fun deletePromotionRun(@PathVariable promotionRunId: ID): ResponseEntity<Ack> =
        ResponseEntity.ok(structureService.deletePromotionRun(promotionRunId))

    protected fun getPromotionLevel(
        branch: Branch,
        promotionLevelId: Int?,
        promotionLevelName: String?,
    ): ResponseEntity<PromotionLevel> =
        ResponseEntity.ok(structureService.getOrCreatePromotionLevel(branch, promotionLevelId, promotionLevelName))

}
