package net.nemerosa.ontrack.common

class TaskNotScheduledException(message: String) :
    BaseException("Task was not launched in the background: %s", message)
