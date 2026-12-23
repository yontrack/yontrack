package net.nemerosa.ontrack.extension.jenkins.client

import java.net.URI

interface JenkinsClient {

    fun getJob(job: String): JenkinsJob

    val info: JenkinsInfo

    /**
     * Runs a job remotely and waits for its completion.
     */
    fun runJob(
        job: String,
        parameters: Map<String, String>,
        retries: Int,
        retriesDelaySeconds: Int,
        buildFeedback: (build: JenkinsBuild) -> Unit,
    ): JenkinsBuild

    /**
     * Fires and forgets a job.
     *
     * @param job Path to the job
     * @param parameters Parameters for the job run
     * @return URI to the queue (null if the job could not be fired)
     */
    fun fireAndForgetJob(job: String, parameters: Map<String, String>): URI?

    /**
     * Gets the state of a queue item, once, without waiting.
     *
     * The queue item is reached through the configured URL of Jenkins whenever its URL allows it.
     *
     * @param queueItemUrl URL of the queue item, as returned by [fireAndForgetJob]
     * @return State of the queue item, null if not available
     */
    fun getQueueItem(queueItemUrl: String): JenkinsQueueItem?

    /**
     * Gets the state of a build, once, without waiting.
     *
     * The build is reached through the configured URL of Jenkins, never through the URL Jenkins reports
     * for it, which is based on its own root URL.
     *
     * @param job Path to the job, as given to [fireAndForgetJob]
     * @param number Number of the build
     * @return State of the build, null if not available
     */
    fun getBuild(job: String, number: Int): JenkinsBuild?

}