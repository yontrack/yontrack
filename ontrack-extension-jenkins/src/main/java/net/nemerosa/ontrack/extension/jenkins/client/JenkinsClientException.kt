package net.nemerosa.ontrack.extension.jenkins.client

import net.nemerosa.ontrack.common.BaseException

abstract class JenkinsClientException : BaseException {

    constructor(message: String, vararg params: Any) : super(message, *params)

    constructor(error: Exception, message: String, vararg params: Any) : super(error, message, *params)
}
