package net.nemerosa.ontrack.model.exceptions

class AccountNameAlreadyDefinedException(name: String) :
    DuplicationException("Another account with name $name already exists.")
