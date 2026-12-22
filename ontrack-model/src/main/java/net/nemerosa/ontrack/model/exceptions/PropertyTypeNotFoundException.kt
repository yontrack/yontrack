package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.common.BaseException

class PropertyTypeNotFoundException(propertyTypeName: String) :
    BaseException("Cannot find property type with name: $propertyTypeName")
