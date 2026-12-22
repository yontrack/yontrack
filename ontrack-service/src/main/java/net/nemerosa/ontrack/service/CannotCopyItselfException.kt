package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.model.exceptions.InputException

class CannotCopyItselfException : InputException("Cannot copy the branch on itself.")
