package net.nemerosa.ontrack.model.exceptions

/**
 * The name is not part of the message: it has never been.
 */
@Suppress("UNUSED_PARAMETER")
class AccountGroupNameAlreadyDefinedException(name: String) :
    DuplicationException("An account group with name %s already exists.")
