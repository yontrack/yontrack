package net.nemerosa.ontrack.model.buildfilter

import net.nemerosa.ontrack.model.exceptions.NotFoundException

class BuildFilterProviderDataParsingException(type: String) :
    NotFoundException("Could not parse filter data for type: $type")
