package net.nemerosa.ontrack.boot.ui

import jakarta.validation.Valid
import net.nemerosa.ontrack.common.Document
import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.settings.PredefinedPromotionLevelService
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.NameDescription
import net.nemerosa.ontrack.model.structure.PredefinedPromotionLevel
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.*
import java.util.*

/**
 * Access to the list of predefined promotion levels.
 *
 * @see PredefinedPromotionLevel
 */
@RestController
@RequestMapping("/rest/admin")
class PredefinedPromotionLevelController(
    private val predefinedPromotionLevelService: PredefinedPromotionLevelService,
) {

    /**
     * Gets the list of predefined promotion levels.
     */
    @RequestMapping(value = ["predefinedPromotionLevels"], method = [RequestMethod.GET])
    fun getPredefinedPromotionLevelList(): List<PredefinedPromotionLevel> =
        predefinedPromotionLevelService.predefinedPromotionLevels

    @RequestMapping(value = ["predefinedPromotionLevels/create"], method = [RequestMethod.POST])
    fun newPredefinedPromotionLevel(@RequestBody @Valid nameDescription: NameDescription): PredefinedPromotionLevel =
        predefinedPromotionLevelService.newPredefinedPromotionLevel(
            PredefinedPromotionLevel.of(
                nameDescription
            )
        )

    @RequestMapping(value = ["predefinedPromotionLevels/{predefinedPromotionLevelId}"], method = [RequestMethod.GET])
    fun getPromotionLevel(@PathVariable predefinedPromotionLevelId: ID): PredefinedPromotionLevel =
        predefinedPromotionLevelService.getPredefinedPromotionLevel(predefinedPromotionLevelId)

    @RequestMapping(value = ["predefinedPromotionLevels/{predefinedPromotionLevelId}/update"], method = [RequestMethod.PUT])
    fun updatePromotionLevel(
        @PathVariable predefinedPromotionLevelId: ID,
        @RequestBody @Valid nameDescription: NameDescription,
    ): PredefinedPromotionLevel {
        // Gets from the repository
        var promotionLevel = predefinedPromotionLevelService.getPredefinedPromotionLevel(predefinedPromotionLevelId)
        // Updates
        promotionLevel = promotionLevel.update(nameDescription)
        // Saves in repository
        predefinedPromotionLevelService.savePredefinedPromotionLevel(promotionLevel)
        // OK
        return promotionLevel
    }

    @RequestMapping(value = ["predefinedPromotionLevels/{predefinedPromotionLevelId}"], method = [RequestMethod.DELETE])
    fun deletePromotionLevel(@PathVariable predefinedPromotionLevelId: ID): Ack =
        predefinedPromotionLevelService.deletePredefinedPromotionLevel(predefinedPromotionLevelId)

    @RequestMapping(value = ["predefinedPromotionLevels/{predefinedPromotionLevelId}/image"], method = [RequestMethod.GET])
    fun getPromotionLevelImage(@PathVariable predefinedPromotionLevelId: ID): Document? =
        predefinedPromotionLevelService.getPredefinedPromotionLevelImage(predefinedPromotionLevelId)

    @PutMapping("predefinedPromotionLevels/{predefinedPromotionLevelId}/image")
    @ResponseStatus(HttpStatus.OK)
    fun putPredefinedPromotionLevelImage(
        @PathVariable predefinedPromotionLevelId: ID,
        @RequestBody imageBase64: String,
    ) {
        predefinedPromotionLevelService.setPredefinedPromotionLevelImage(
            predefinedPromotionLevelId,
            Document(
                "image/png",
                Base64.getDecoder().decode(imageBase64)
            )
        )
    }

}
