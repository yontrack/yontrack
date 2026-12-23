package net.nemerosa.ontrack.extension.jenkins.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.nemerosa.ontrack.common.untilTimeout
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import java.net.URI
import java.time.Duration

class DefaultJenkinsClient(
    url: String,
    private val client: RestClient,
) : AbstractJenkinsClient(
    url
) {

    private val logger: Logger = LoggerFactory.getLogger(DefaultJenkinsClient::class.java)

    private val crumbs: JenkinsCrumbs by lazy {
        runBlocking {
            untilTimeout("Getting Jenkins authentication crumbs") {
                client.get().uri("/crumbIssuer/api/json").retrieve().body(JenkinsCrumbs::class.java)
            }
        }
    }

    override val info: JenkinsInfo
        get() =
            client.get().uri("/api/json").retrieve().body(JenkinsInfo::class.java) ?: error("Cannot get Jenkins info")

    override fun fireAndForgetJob(job: String, parameters: Map<String, String>): URI? {
        val path = getJobPath(job)
        return launchJob(path, parameters)
    }

    private fun launchJob(path: String, parameters: Map<String, String>): URI? {
        return runBlocking {
            logger.debug("run,path={},parameters={}", path, parameters)

            // Build without parameters
            if (parameters.isEmpty()) {
                withContext(Dispatchers.IO) {
                    client.post()
                        .uri("$path/build")
                        .body("")
                        .retrieve()
                        .toBodilessEntity()
                        .headers.location
                }
            }

            // Build with parameters
            else {
                // Query
                val map = LinkedMultiValueMap<String, Any>()
                parameters.forEach { (key, value) ->
                    map.add(key, value)
                }

                // Headers (form)
                val headers = createCSRFHeaders()
                headers.contentType = MediaType.MULTIPART_FORM_DATA

                // Launches the job with parameters and get the queue item
                withContext(Dispatchers.IO) {
                    client.post()
                        .uri("$path/buildWithParameters")
                        .headers { it.addAll(headers) }
                        .body(map)
                        .retrieve()
                        .toBodilessEntity()
                        .headers.location
                }
            }
        }
    }

    override fun runJob(
        job: String,
        parameters: Map<String, String>,
        retries: Int,
        retriesDelaySeconds: Int,
        buildFeedback: (build: JenkinsBuild) -> Unit,
    ): JenkinsBuild {
        val retriesDelay = Duration.ofSeconds(retriesDelaySeconds.toLong())
        return runBlocking {

            val path = getJobPath(job)

            val queueItemURI: URI? = launchJob(path, parameters)

            if (queueItemURI == null) {
                error("Cannot fire job $path")
            } else {
                // We must now monitor the state of the queue item
                // Until `cancelled` is true, or `executable` contains a valid link
                val executable: JenkinsBuildId =
                    untilTimeout("Waiting for $queueItemURI to be scheduled", retries, retriesDelay) {
                        logger.debug("queued={},job={},path={},parameters={}", queueItemURI, job, path, parameters)
                        getQueueStatus(queueItemURI)
                    }
                // Waits for its completion
                untilTimeout("Waiting for build completion at ${executable.url(path)}", retries, retriesDelay) {
                    logger.debug("build={},job={},path={},parameters={}", executable.number, job, path, parameters)
                    val build = getBuild(path, executable)
                    // Feedback
                    if (build != null) {
                        buildFeedback(build)
                    }
                    // Going on
                    build?.takeIf { !build.building }
                }
            }
        }
    }

    companion object {
        /**
         * Path of the queue items, under the root URL of Jenkins.
         */
        private const val QUEUE_ITEM_PATH = "/queue/item/"
    }

    private fun createCSRFHeaders(): HttpHeaders {
        val headers = HttpHeaders()
        headers.add(crumbs.crumbRequestField, crumbs.crumb)
        return headers
    }

    /**
     * The URL of a queue item is based on the root URL of Jenkins, which can differ from the configured
     * one: the item is reached through its path relative to the configured URL whenever it can be found.
     * Otherwise, its URL is used as it is, as an [URI], so that it is not encoded again.
     */
    override fun getQueueItem(queueItemUrl: String): JenkinsQueueItem? {
        val base = queueItemUrl.trimEnd('/')
        val queueIndex = base.indexOf(QUEUE_ITEM_PATH)
        val spec = client.get()
        val request = when {
            queueIndex >= 0 -> spec.uri("${base.substring(queueIndex)}/api/json")
            else -> spec.uri(URI.create("$base/api/json"))
        }
        return request.retrieve().body(JenkinsQueueItem::class.java)
    }

    override fun getBuild(job: String, number: Int): JenkinsBuild? =
        getBuild(getJobPath(job), JenkinsBuildId(number = number))

    private fun getQueueStatus(queueItemURI: URI): JenkinsBuildId? {
        val queueItem: JenkinsQueueItem? = getQueueItem(queueItemURI.toString())
        return if (queueItem != null) {
            when {
                queueItem.cancelled != null && queueItem.cancelled -> throw JenkinsJobCancelledException(queueItemURI.toString())
                queueItem.executable != null -> queueItem.executable
                else -> null
            }
        } else {
            null
        }
    }

    private fun getBuild(
        job: String,
        buildId: JenkinsBuildId,
    ): JenkinsBuild? {
        val buildInfoUrl = "${buildId.url(job)}/api/json"
        return client.get().uri(buildInfoUrl).retrieve().body(JenkinsBuild::class.java)
    }
}