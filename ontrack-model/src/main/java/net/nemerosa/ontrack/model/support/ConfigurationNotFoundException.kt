package net.nemerosa.ontrack.model.support

import net.nemerosa.ontrack.model.exceptions.NotFoundException

class ConfigurationNotFoundException(name: String) : NotFoundException("Configuration not found: $name.")
