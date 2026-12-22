package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.common.BaseException

class ValidationRunStatusChangeForbiddenException(from: String, to: String) :
    BaseException("[$from] --> [$to] change is not allowed.")
