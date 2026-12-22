package net.nemerosa.ontrack.model.buildfilter

import net.nemerosa.ontrack.model.exceptions.NotFoundException

class BuildFilterProviderNotFoundException(type: String) : NotFoundException("Build filter provider not found: $type")
