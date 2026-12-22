package net.nemerosa.ontrack.common

class ProcessExitException(
    val exit: Int,
    error: String?,
) : ProcessException(error)
