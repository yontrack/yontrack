package net.nemerosa.ontrack.extension.git.model

import net.nemerosa.ontrack.common.BaseException

class BuildGitCommitLinkNotFoundException(id: String) :
    BaseException("Build Git commit link not found: %s", id)
