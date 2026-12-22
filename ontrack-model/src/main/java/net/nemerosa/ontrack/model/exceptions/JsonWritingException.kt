package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.common.BaseException

class JsonWritingException(ex: Exception) : BaseException(ex, "Cannot save configuration")
