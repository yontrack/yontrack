package net.nemerosa.ontrack.model.exceptions

class BuildNameAlreadyDefinedException(name: String) : DuplicationException("Build name already exists: $name")
