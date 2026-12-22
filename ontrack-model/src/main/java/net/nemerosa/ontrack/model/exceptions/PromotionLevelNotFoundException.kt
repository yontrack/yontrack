package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.model.structure.ID

class PromotionLevelNotFoundException : NotFoundException {

    constructor(id: ID) : super("Promotion level ID not found: $id")

    constructor(project: String?, branch: String?, promotionLevel: String?) :
            super("Promotion level not found: $project/$branch/$promotionLevel")
}
