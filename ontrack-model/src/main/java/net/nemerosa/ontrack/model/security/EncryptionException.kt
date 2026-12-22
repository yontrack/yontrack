package net.nemerosa.ontrack.model.security

import net.nemerosa.ontrack.common.BaseException

class EncryptionException(ex: Exception) : BaseException(ex, "Problem with encryption: $ex")
