package net.nemerosa.ontrack.common

class TaskCancelledException(message: String) : BaseException("Task was cancelled: %s", message)
