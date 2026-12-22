package net.nemerosa.ontrack.extension.scm

import net.nemerosa.ontrack.model.exceptions.NotFoundException

class SCMFileChangeFilterNotFound(name: String?) :
    NotFoundException("Change log file filter with name %s cannot be found.", name.toString())
