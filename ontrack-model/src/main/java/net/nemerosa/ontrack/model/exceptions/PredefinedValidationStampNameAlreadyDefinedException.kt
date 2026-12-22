package net.nemerosa.ontrack.model.exceptions

class PredefinedValidationStampNameAlreadyDefinedException(name: String) :
    DuplicationException("Predefined validation stamp name already exists: $name")
