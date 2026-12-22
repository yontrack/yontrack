package net.nemerosa.ontrack.extension.api.model

import net.nemerosa.ontrack.model.exceptions.InputException

class ExportRequestGroupingFormatException(grouping: String) :
    InputException("Wrong grouping specification: %s", grouping)
