package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.model.structure.ID

class BranchNotFoundException : NotFoundException {

    constructor(id: ID) : super("Branch ID not found: $id")

    constructor(project: String?, branch: String?) : super("Branch not found: $project/$branch")
}
