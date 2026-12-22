package net.nemerosa.ontrack.model.extension

import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.model.structure.PropertyType
import java.util.Optional

interface PromotionLevelPropertyType<T> : PropertyType<T> {

    fun getOrCreatePromotionLevel(value: T, branch: Branch, promotionLevelName: String): Optional<PromotionLevel>

}
