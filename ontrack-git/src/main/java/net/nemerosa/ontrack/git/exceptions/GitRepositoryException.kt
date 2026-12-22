package net.nemerosa.ontrack.git.exceptions

import net.nemerosa.ontrack.common.BaseException

abstract class GitRepositoryException : BaseException {

    /**
     * A message, used as it is: it never goes through [String.format].
     */
    constructor(message: String?) : super(message)

    /**
     * A message, used as it is, and its cause.
     */
    constructor(ex: Exception?, message: String?) : super(ex, message)

    constructor(pattern: String, vararg parameters: Any?) : super(pattern, *parameters)

    constructor(ex: Exception?, pattern: String, vararg parameters: Any?) : super(ex, pattern, *parameters)
}
