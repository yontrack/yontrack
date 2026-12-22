package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.model.structure.ID

class ValidationStampNotFoundException : NotFoundException {

    constructor(id: ID) : super("Validation stamp ID not found: $id")

    constructor(project: String?, branch: String?, validationStamp: String?) :
            super("Validation stamp not found: $project/$branch/$validationStamp")
}
