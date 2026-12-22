package net.nemerosa.ontrack.model.support

import net.nemerosa.ontrack.model.exceptions.InputException

/**
 * Thrown when a validation error occurs when creating or updating a configuration.
 */
class ConfigurationValidationException(configuration: Configuration<*>, message: String?) :
    InputException(extractMessage(configuration, message)) {

    private companion object {
        fun extractMessage(configuration: Configuration<*>, message: String?): String =
            if (!message.isNullOrBlank()) {
                message
            } else {
                "Cannot connect to ${configuration.name}"
            }
    }
}
