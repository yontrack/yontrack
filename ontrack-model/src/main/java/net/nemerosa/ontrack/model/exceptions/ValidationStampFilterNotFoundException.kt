package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.model.structure.ID

class ValidationStampFilterNotFoundException(filterId: ID) :
    NotFoundException("Validation stamp filter with ID $filterId not found")
