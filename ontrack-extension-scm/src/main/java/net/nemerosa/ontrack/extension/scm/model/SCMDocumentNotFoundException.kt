package net.nemerosa.ontrack.extension.scm.model

import net.nemerosa.ontrack.model.exceptions.NotFoundException

class SCMDocumentNotFoundException(path: String) :
    NotFoundException("Path %s not found", path)
