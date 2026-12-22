package net.nemerosa.ontrack.model.exceptions

class AccountGroupMappingNameAlreadyDefinedException(name: String) :
    DuplicationException("Another account group mapping with name $name already exists.")
