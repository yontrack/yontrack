package net.nemerosa.ontrack.model.exceptions

class RoleNotFoundException(name: String) : NotFoundException("Role not found: $name")
