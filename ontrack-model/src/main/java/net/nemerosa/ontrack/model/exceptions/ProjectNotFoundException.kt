package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.model.structure.ID

class ProjectNotFoundException : NotFoundException {

    constructor(id: ID) : super("Project ID not found: $id")

    constructor(name: String?) : super("Project name not found: $name")
}
