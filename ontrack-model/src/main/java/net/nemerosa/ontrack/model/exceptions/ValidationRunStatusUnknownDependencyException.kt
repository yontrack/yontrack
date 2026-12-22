package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.common.BaseException

class ValidationRunStatusUnknownDependencyException(status: String, dependency: String) :
    BaseException("Status [$status] has an unknown dependency: $dependency.")
