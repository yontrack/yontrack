package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.model.structure.ID

class BuildNotFoundException : NotFoundException {

    constructor(id: ID) : super("Build ID not found: $id")

    constructor(project: String?, branch: String?, build: String?) : super("Build not found: $project/$branch/$build")

    constructor(project: String?, build: String?) : super("Build not found: $project/$build")
}
