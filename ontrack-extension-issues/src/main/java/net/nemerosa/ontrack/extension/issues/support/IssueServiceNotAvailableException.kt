package net.nemerosa.ontrack.extension.issues.support

import net.nemerosa.ontrack.common.BaseException

class IssueServiceNotAvailableException(id: String) :
    BaseException("Issue service [%s] cannot be found or is not enabled", id)
