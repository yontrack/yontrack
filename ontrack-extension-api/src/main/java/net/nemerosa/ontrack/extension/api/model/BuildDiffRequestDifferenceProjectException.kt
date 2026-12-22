package net.nemerosa.ontrack.extension.api.model

import net.nemerosa.ontrack.model.exceptions.InputException

class BuildDiffRequestDifferenceProjectException :
    InputException("A diff between two builds can only be done on the same project.")
