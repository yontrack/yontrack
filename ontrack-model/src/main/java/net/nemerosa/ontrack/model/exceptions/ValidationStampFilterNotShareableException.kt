package net.nemerosa.ontrack.model.exceptions

class ValidationStampFilterNotShareableException(name: String, reason: String) :
    InputException("Validation stamp filter with name \"$name\" cannot be shared: $reason")
