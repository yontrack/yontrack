package net.nemerosa.ontrack.extension.git.model

import net.nemerosa.ontrack.model.exceptions.NotFoundException

class GitIssueNotFoundException(key: String) :
    NotFoundException("Issue key not found: %s", key)
