package net.nemerosa.ontrack.extension.git.support

import net.nemerosa.ontrack.common.BaseException

class NoGitCommitPropertyException(build: String) :
    BaseException("No Git Commit property found on build %s", build)
