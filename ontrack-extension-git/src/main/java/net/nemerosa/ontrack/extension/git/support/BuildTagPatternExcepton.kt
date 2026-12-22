package net.nemerosa.ontrack.extension.git.support

import net.nemerosa.ontrack.common.BaseException

class BuildTagPatternExcepton(pattern: String, name: String) :
    BaseException("The %s build name does not match tag pattern %s", name, pattern)
