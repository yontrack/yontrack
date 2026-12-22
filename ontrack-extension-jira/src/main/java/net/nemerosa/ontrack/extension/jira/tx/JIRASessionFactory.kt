package net.nemerosa.ontrack.extension.jira.tx

import net.nemerosa.ontrack.extension.jira.JIRAConfiguration

interface JIRASessionFactory {

    fun create(configuration: JIRAConfiguration): JIRASession

}
