package net.nemerosa.ontrack.model.exceptions

abstract class DuplicationException : InputException {

    /**
     * A message, used as it is: it never goes through [String.format].
     */
    constructor(message: String) : super(message)

    constructor(pattern: String, vararg parameters: Any) : super(pattern, *parameters)
}
