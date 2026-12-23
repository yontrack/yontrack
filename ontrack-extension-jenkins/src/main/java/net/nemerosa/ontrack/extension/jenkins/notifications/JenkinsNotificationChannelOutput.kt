package net.nemerosa.ontrack.extension.jenkins.notifications

import net.nemerosa.ontrack.model.docs.DocumentationField
import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingState
import net.nemerosa.ontrack.model.docs.DocumentationList

data class JenkinsNotificationChannelOutput(
    @APIDescription("URL to the job")
    val jobUrl: String,
    @APIDescription("URL to the build, as Jenkins reports it, for display (only available when call mode is SYNC)")
    val buildUrl: String?,
    @APIDescription("Parameters sent to the job")
    @DocumentationList
    val parameters: List<JenkinsNotificationChannelConfigParam>,
    @APIDescription("Path to the job, as triggered")
    val job: String? = null,
    @APIDescription("Number of the build (only available when call mode is SYNC, once the build is scheduled)")
    val buildNumber: Int? = null,
    @APIDescription("URL to the queue item of the triggered build (only available when call mode is SYNC)")
    val queueItemUrl: String? = null,
    @APIDescription("Background wait for the end of the build (only available when call mode is SYNC)")
    @DocumentationField
    val polling: NotificationPollingState? = null,
) {
    fun withBuildUrl(buildUrl: String?) = copy(buildUrl = buildUrl)

    fun withBuild(buildNumber: Int, buildUrl: String?) = copy(buildNumber = buildNumber, buildUrl = buildUrl)
}
