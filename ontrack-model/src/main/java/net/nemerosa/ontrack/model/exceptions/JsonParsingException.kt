package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.common.BaseException

class JsonParsingException(ex: Exception) : BaseException(ex, "Cannot parse json")
