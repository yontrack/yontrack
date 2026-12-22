package net.nemerosa.ontrack.common

class TaskInterruptedException(message: String) : BaseException("Task was interrupted: %s", message)
