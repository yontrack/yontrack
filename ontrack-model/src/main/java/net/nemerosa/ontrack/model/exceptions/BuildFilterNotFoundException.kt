package net.nemerosa.ontrack.model.exceptions

class BuildFilterNotFoundException(name: String) : NotFoundException("Build filter not defined: $name")
