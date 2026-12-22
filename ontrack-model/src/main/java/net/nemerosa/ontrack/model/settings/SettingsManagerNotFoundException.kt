package net.nemerosa.ontrack.model.settings

import net.nemerosa.ontrack.model.exceptions.NotFoundException

class SettingsManagerNotFoundException(type: String) : NotFoundException("Settings with type $type cannot be found")
