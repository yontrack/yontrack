package net.nemerosa.ontrack.model.exceptions

class ValidationStampFilterNameAlreadyDefinedException(name: String) :
    InputException("Validation stamp filter with name \"$name\" already exists in its context")
