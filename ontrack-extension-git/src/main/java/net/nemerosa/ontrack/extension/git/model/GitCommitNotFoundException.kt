package net.nemerosa.ontrack.extension.git.model

import net.nemerosa.ontrack.model.exceptions.NotFoundException

class GitCommitNotFoundException(commit: String) :
    NotFoundException("Commit not found: %s", commit)
