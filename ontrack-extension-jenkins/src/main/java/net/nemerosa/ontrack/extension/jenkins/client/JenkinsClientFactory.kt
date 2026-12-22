package net.nemerosa.ontrack.extension.jenkins.client

import net.nemerosa.ontrack.extension.jenkins.JenkinsConfiguration

interface JenkinsClientFactory {

    fun getClient(configuration: JenkinsConfiguration): JenkinsClient

}
