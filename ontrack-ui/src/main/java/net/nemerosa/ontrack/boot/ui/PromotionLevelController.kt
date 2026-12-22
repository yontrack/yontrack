package net.nemerosa.ontrack.boot.ui

import jakarta.servlet.http.HttpServletResponse
import jakarta.validation.Valid
import net.nemerosa.ontrack.common.Document
import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.structure.*
import net.nemerosa.ontrack.ui.support.UIUtils.setupDefaultImageCache
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.util.*

@RestController
@RequestMapping("/rest/structure")
class PromotionLevelController(
    private val structureService: StructureService,
) {

    // Promotion levels

    @RequestMapping(value = ["branches/{branchId}/promotionLevels"], method = [RequestMethod.GET])
    fun getPromotionLevelListForBranch(@PathVariable branchId: ID): List<PromotionLevel> =
        structureService.getPromotionLevelListForBranch(branchId)

    @RequestMapping(value = ["branches/{branchId}/promotionLevels/reorder"], method = [RequestMethod.PUT])
    fun reorderPromotionLevelListForBranch(
        @PathVariable branchId: ID,
        @RequestBody reordering: Reordering,
    ): List<PromotionLevel> {
        // Reordering
        structureService.reorderPromotionLevels(branchId, reordering)
        // OK
        return getPromotionLevelListForBranch(branchId)
    }

    @RequestMapping(value = ["branches/{branchId}/promotionLevels/create"], method = [RequestMethod.POST])
    fun newPromotionLevel(
        @PathVariable branchId: ID,
        @RequestBody @Valid nameDescription: NameDescription,
    ): ResponseEntity<PromotionLevel> {
        // Gets the holding branch
        val branch = structureService.getBranch(branchId)
        // Creates a new promotion level
        var promotionLevel = PromotionLevel.of(branch, nameDescription)
        // Saves it into the repository
        promotionLevel = structureService.newPromotionLevel(promotionLevel)
        // OK
        return ResponseEntity.ok(promotionLevel)
    }

    @RequestMapping(value = ["promotionLevels/{promotionLevelId}"], method = [RequestMethod.GET])
    fun getPromotionLevel(@PathVariable promotionLevelId: ID): ResponseEntity<PromotionLevel> =
        ResponseEntity.ok(structureService.getPromotionLevel(promotionLevelId))

    @RequestMapping(value = ["promotionLevels/{promotionLevelId}/update"], method = [RequestMethod.PUT])
    fun updatePromotionLevel(
        @PathVariable promotionLevelId: ID,
        @RequestBody @Valid nameDescription: NameDescription,
    ): ResponseEntity<PromotionLevel> {
        // Gets from the repository
        var promotionLevel = structureService.getPromotionLevel(promotionLevelId)
        // Updates
        promotionLevel = promotionLevel.update(nameDescription)
        // Saves in repository
        structureService.savePromotionLevel(promotionLevel)
        // As resource
        return ResponseEntity.ok(promotionLevel)
    }

    @RequestMapping(value = ["promotionLevels/{promotionLevelId}"], method = [RequestMethod.DELETE])
    fun deletePromotionLevel(@PathVariable promotionLevelId: ID): ResponseEntity<Ack> =
        ResponseEntity.ok(structureService.deletePromotionLevel(promotionLevelId))

    @GetMapping("promotionLevels/{promotionLevelId}/image")
    fun getPromotionLevelImage_(response: HttpServletResponse, @PathVariable promotionLevelId: Int): Document {
        val document = structureService.getPromotionLevelImage(ID.of(promotionLevelId))
        setupDefaultImageCache(response, document)
        return document
    }

    @PutMapping("promotionLevels/{promotionLevelId}/image")
    @ResponseStatus(HttpStatus.OK)
    fun putPromotionLevelImage(@PathVariable promotionLevelId: ID, @RequestBody imageBase64: String) {
        structureService.setPromotionLevelImage(
            promotionLevelId,
            Document(
                "image/png",
                Base64.getDecoder().decode(imageBase64)
            )
        )
    }

    /**
     * Bulk update of all promotion levels in other projects/branches and in predefined promotion levels,
     * following the model designed by the promotion level ID.
     *
     * @param promotionLevelId ID of the promotion level model
     * @return Result of the update
     */
    @PutMapping("promotionLevels/{promotionLevelId}/bulk")
    fun bulkUpdate(@PathVariable promotionLevelId: ID): ResponseEntity<Ack> =
        ResponseEntity.ok(structureService.bulkUpdatePromotionLevels(promotionLevelId))

}
