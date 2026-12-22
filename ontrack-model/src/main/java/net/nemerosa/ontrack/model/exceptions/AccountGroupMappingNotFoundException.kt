package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.model.structure.ID

class AccountGroupMappingNotFoundException(id: ID) : NotFoundException("Account group mapping ID not found: $id")
