package net.nemerosa.ontrack.model.settings

import net.nemerosa.ontrack.model.exceptions.InputException

/**
 * The message of the error is not part of the message: it has never been.
 */
@Suppress("UNUSED_PARAMETER")
class SettingsValidationException(ex: Exception) : InputException("Cannot read the settings")
