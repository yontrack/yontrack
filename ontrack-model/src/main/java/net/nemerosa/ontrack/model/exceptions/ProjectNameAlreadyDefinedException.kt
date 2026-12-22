package net.nemerosa.ontrack.model.exceptions

class ProjectNameAlreadyDefinedException(name: String) : DuplicationException("Project name already exists: $name")
