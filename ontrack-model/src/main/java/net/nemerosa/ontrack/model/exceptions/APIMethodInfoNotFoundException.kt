package net.nemerosa.ontrack.model.exceptions

class APIMethodInfoNotFoundException(path: String) : NotFoundException("API information for path [$path] not found.")
