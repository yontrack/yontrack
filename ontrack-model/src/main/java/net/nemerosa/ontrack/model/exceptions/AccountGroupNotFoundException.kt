package net.nemerosa.ontrack.model.exceptions

import net.nemerosa.ontrack.model.structure.ID

class AccountGroupNotFoundException(id: ID) : NotFoundException("Account group ID not found: $id")
