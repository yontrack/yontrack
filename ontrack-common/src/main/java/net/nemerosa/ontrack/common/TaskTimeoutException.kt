package net.nemerosa.ontrack.common

class TaskTimeoutException(message: String, seconds: Long) :
    BaseException("Timeout for the task after %d seconds: %s", seconds, message)
