package net.nemerosa.ontrack.model.exceptions

class BranchNameAlreadyDefinedException(name: String) : DuplicationException("Branch name already exists: $name")
