package net.nemerosa.ontrack.extension.jenkins.mock

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfiguration
import net.nemerosa.ontrack.extension.jenkins.client.AbstractJenkinsClient
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsBuild
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsBuildId
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsInfo
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsQueueItem
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingTime
import java.net.URI
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory Jenkins.
 *
 * A triggered build is scheduled at once, and is building for `waiting` milliseconds of the [time] it is
 * given, the one of the polling of notifications: in tests, a fake time makes it end without waiting.
 */
class MockJenkinsClient(
    configuration: JenkinsConfiguration,
    private val time: NotificationPollingTime = NotificationPollingTime.SYSTEM,
) : AbstractJenkinsClient(
    url = configuration.url,
) {

    /**
     * Concurrent: the nodes of a workflow run in parallel, and two of them may build jobs of the
     * same mock Jenkins at once.
     */
    val jobs: MutableMap<String, MockJenkinsJob> = ConcurrentHashMap()

    /**
     * Triggered builds, indexed by their URL
     */
    private val triggeredBuilds: MutableMap<String, TriggeredBuild> = ConcurrentHashMap()

    /**
     * Triggered builds, indexed by the URL of their queue item
     */
    private val queueItems: MutableMap<String, TriggeredBuild> = ConcurrentHashMap()

    override val info: JenkinsInfo
        get() = TODO("Not yet implemented")

    override fun runJob(
        job: String,
        parameters: Map<String, String>,
        retries: Int,
        retriesDelaySeconds: Int,
        buildFeedback: (build: JenkinsBuild) -> Unit,
    ): JenkinsBuild {
        val build = jobs.computeIfAbsent(job) { MockJenkinsJob(job) }.build(parameters)
        val result = parameters[PARAM_RESULT] ?: "SUCCESS"
        val waiting: Long? = parameters[PARAM_WAITING]?.toLong()?.let(::clampWaiting)
        if (waiting != null) {
            // Creating the ongoing build
            val ongoingBuild = JenkinsBuild(
                id = build.number.toString(),
                building = true,
                url = buildUrl(job, build.number),
                result = null,
            )
            // Feedback
            buildFeedback(ongoingBuild)
            // Waiting
            runBlocking {
                delay(waiting)
            }
        }
        return JenkinsBuild(
            id = build.number.toString(),
            building = false,
            url = buildUrl(job, build.number),
            result = result,
        )
    }

    override fun fireAndForgetJob(job: String, parameters: Map<String, String>): URI? {
        if (parameters["queued"] == "false") {
            return null
        } else {
            val build = jobs.computeIfAbsent(job) { MockJenkinsJob(job) }.build(parameters)
            val triggered = TriggeredBuild(
                number = build.number,
                url = buildUrl(job, build.number),
                result = parameters[PARAM_RESULT] ?: "SUCCESS",
                end = time.now().plusNanos(
                    (parameters[PARAM_WAITING]?.toLongOrNull()?.let(::clampWaiting) ?: 0L) * 1_000_000L
                ),
            )
            val queueItemUrl = "$url/queue/item/$job/${build.number}"
            triggeredBuilds[triggered.url] = triggered
            queueItems[queueItemUrl] = triggered
            return URI(queueItemUrl)
        }
    }

    /**
     * A triggered build is scheduled at once.
     */
    override fun getQueueItem(queueItemUrl: String): JenkinsQueueItem? =
        queueItems[queueItemUrl]?.let { triggered ->
            JenkinsQueueItem(
                cancelled = false,
                executable = JenkinsBuildId(number = triggered.number, url = triggered.url),
            )
        }

    override fun getBuild(job: String, number: Int): JenkinsBuild? =
        triggeredBuilds[buildUrl(job, number)]?.let { triggered ->
            val building = time.now().isBefore(triggered.end)
            JenkinsBuild(
                id = triggered.number.toString(),
                building = building,
                url = triggered.url,
                result = if (building) null else triggered.result,
            )
        }

    private fun buildUrl(job: String, number: Int) = "$url/$job/$number"

    private data class TriggeredBuild(
        val number: Int,
        val url: String,
        val result: String,
        val end: LocalDateTime,
    )

    companion object {
        /**
         * Ceiling of the `waiting` parameter: enabled outside of the `dev` profile, a build must not
         * be able to park the thread running it indefinitely.
         */
        const val MAX_WAITING_MS = 60_000L

        fun clampWaiting(waiting: Long): Long = waiting.coerceIn(0L, MAX_WAITING_MS)

        private const val PARAM_RESULT = "result"
        private const val PARAM_WAITING = "waiting"
    }
}
