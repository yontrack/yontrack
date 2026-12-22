package net.nemerosa.ontrack.model.exceptions

class ValidationStampNameAlreadyDefinedException(name: String) :
    DuplicationException("Validation stamp name already exists: $name")
