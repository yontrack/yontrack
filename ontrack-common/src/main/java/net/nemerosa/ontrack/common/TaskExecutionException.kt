package net.nemerosa.ontrack.common

class TaskExecutionException(message: String, cause: Throwable?) :
    BaseException("Task was interrupted: %s", message) {
    init {
        initCause(cause)
    }
}
