package net.nemerosa.ontrack.extension.jenkins.notifications

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfiguration
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfigurationService
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsBuild
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsBuildId
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsClient
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsClientFactory
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsJob
import net.nemerosa.ontrack.extension.jenkins.client.JenkinsQueueItem
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResultType
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingClock
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingState
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingTime
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecord
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordResult
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventFactoryImpl
import net.nemerosa.ontrack.model.events.EventTemplatingService
import net.nemerosa.ontrack.model.structure.*
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.node.NullNode
import java.net.URI
import java.time.Duration
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class JenkinsNotificationChannelTest {

    private lateinit var jenkinsClientFactory: JenkinsClientFactory
    private lateinit var jenkinsClient: JenkinsClient

    private lateinit var jenkinsNotificationChannel: JenkinsNotificationChannel

    private lateinit var eventTemplatingService: EventTemplatingService

    private lateinit var notificationPollingClock: NotificationPollingClock

    private lateinit var jenkinsConfigName: String
    private lateinit var jenkinsConfig: JenkinsConfiguration
    private lateinit var jenkinsConfigurationService: JenkinsConfigurationService

    @BeforeEach
    fun init() {
        jenkinsConfigName = uid("jc")
        jenkinsConfig = JenkinsConfiguration(
            name = jenkinsConfigName,
            url = URL,
            user = "someuser",
            password = "somepassword"
        )

        jenkinsConfigurationService = mockk()
        every { jenkinsConfigurationService.findConfiguration(jenkinsConfigName) } returns jenkinsConfig

        jenkinsClient = mockk()
        every { jenkinsClient.getJob(JOB) } returns JenkinsJob(
            name = "job",
            url = "${URL}/${JOB}"
        )

        jenkinsClientFactory = mockk()
        every { jenkinsClientFactory.getClient(jenkinsConfig) } returns jenkinsClient

        eventTemplatingService = mockk()

        notificationPollingClock = NotificationPollingClock()
        notificationPollingClock.time = object : NotificationPollingTime {
            override fun now(): LocalDateTime = NOW
            override fun sleep(duration: Duration) {}
        }

        jenkinsNotificationChannel = JenkinsNotificationChannel(
            jenkinsConfigurationService,
            jenkinsClientFactory,
            eventTemplatingService,
            notificationPollingClock,
        )
    }

    @Test
    fun `Async job successfully queued`() {
        val config = newJenkinsNotificationConfig()
        val event = newPromotionRunEvent()

        every { jenkinsClient.fireAndForgetJob(JOB, emptyMap()) } returns URI("uri:queue")

        val result = jenkinsNotificationChannel.publish("1", config, event, emptyMap(), null) { it }

        assertEquals(NotificationResultType.OK, result.type)
        assertNull(result.output?.polling)
    }

    @Test
    fun `Async job with parameters successfully queued`() {
        val config = newJenkinsNotificationConfig(
            parameters = mapOf(
                "PROMOTION" to PROMOTION
            )
        )
        val event = newPromotionRunEvent()

        every {
            jenkinsClient.fireAndForgetJob(
                JOB, mapOf(
                    "PROMOTION" to PROMOTION,
                )
            )
        } returns URI("uri:queue")

        val result = jenkinsNotificationChannel.publish("1", config, event, emptyMap(), null) { it }

        assertEquals(NotificationResultType.OK, result.type)
    }

    @Test
    fun `Async job not successfully queued`() {
        val config = newJenkinsNotificationConfig()
        val event = newPromotionRunEvent()

        every { jenkinsClient.fireAndForgetJob(JOB, emptyMap()) } returns null

        val result = jenkinsNotificationChannel.publish("1", config, event, emptyMap(), null) { it }

        assertEquals(NotificationResultType.ERROR, result.type)
    }

    @Test
    fun `Sync job triggered once and waited for in the background`() {
        val config = newJenkinsNotificationConfig(
            callMode = JenkinsNotificationChannelConfigCallMode.SYNC,
            timeout = 600,
        )
        val event = newPromotionRunEvent()

        every { jenkinsClient.fireAndForgetJob(JOB, emptyMap()) } returns URI(QUEUE_ITEM)

        val result = jenkinsNotificationChannel.publish("1", config, event, emptyMap(), null) { it }

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertNotNull(result.output) { output ->
            assertEquals("https://jenkins/folder/job", output.jobUrl)
            assertEquals(JOB, output.job)
            assertNull(output.buildUrl)
            assertNull(output.buildNumber)
            assertEquals(QUEUE_ITEM, output.queueItemUrl)
            assertEquals(
                NotificationPollingState(
                    intervalSeconds = 30,
                    timeoutSeconds = 600,
                    deadline = NOW.plusSeconds(600),
                    nextPollAt = NOW,
                ),
                output.polling
            )
        }
        verify(exactly = 1) { jenkinsClient.fireAndForgetJob(JOB, emptyMap()) }
        verify(exactly = 0) { jenkinsClient.runJob(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `Sync job which cannot be triggered`() {
        val config = newJenkinsNotificationConfig(
            callMode = JenkinsNotificationChannelConfigCallMode.SYNC
        )
        val event = newPromotionRunEvent()

        every { jenkinsClient.fireAndForgetJob(JOB, emptyMap()) } returns null

        val result = jenkinsNotificationChannel.publish("1", config, event, emptyMap(), null) { it }

        assertEquals(NotificationResultType.ERROR, result.type)
        assertNull(result.output?.polling)
    }

    @Test
    fun `Poll - queue item not scheduled yet`() {
        every { jenkinsClient.getQueueItem(QUEUE_ITEM) } returns JenkinsQueueItem(cancelled = false, executable = null)

        val result = jenkinsNotificationChannel.poll(record(pendingOutput()))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertNull(result.output?.buildUrl)
        verify(exactly = 0) { jenkinsClient.getBuild(any(), any()) }
    }

    @Test
    fun `Poll - queue item not available`() {
        every { jenkinsClient.getQueueItem(QUEUE_ITEM) } returns null

        val result = jenkinsNotificationChannel.poll(record(pendingOutput()))

        assertEquals(NotificationResultType.ASYNC, result.type)
    }

    @Test
    fun `Poll - failing call to Jenkins keeps the notification pending`() {
        every { jenkinsClient.getQueueItem(QUEUE_ITEM) } throws RuntimeException("Connection refused")

        val result = jenkinsNotificationChannel.poll(record(pendingOutput()))

        assertEquals(NotificationResultType.ASYNC, result.type)
    }

    @Test
    fun `Poll - queue item cancelled`() {
        every { jenkinsClient.getQueueItem(QUEUE_ITEM) } returns JenkinsQueueItem(cancelled = true, executable = null)

        val result = jenkinsNotificationChannel.poll(record(pendingOutput()))

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("Jenkins job at $QUEUE_ITEM has been cancelled.", result.message)
    }

    @Test
    fun `Poll - queue item scheduled, build checked at once and still building`() {
        every { jenkinsClient.getQueueItem(QUEUE_ITEM) } returns JenkinsQueueItem(
            cancelled = false,
            executable = JenkinsBuildId(number = 12, url = BUILD),
        )
        every { jenkinsClient.getBuild(JOB, 12) } returns jenkinsBuild(building = true, result = null)

        val result = jenkinsNotificationChannel.poll(record(pendingOutput()))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertNotNull(result.output) { output ->
            assertEquals(BUILD, output.buildUrl)
            assertEquals(12, output.buildNumber)
            assertEquals(QUEUE_ITEM, output.queueItemUrl)
        }
    }

    @Test
    fun `Poll - queue item scheduled and build already finished`() {
        every { jenkinsClient.getQueueItem(QUEUE_ITEM) } returns JenkinsQueueItem(
            cancelled = false,
            executable = JenkinsBuildId(number = 12, url = BUILD),
        )
        every { jenkinsClient.getBuild(JOB, 12) } returns jenkinsBuild(building = false, result = "SUCCESS")

        val result = jenkinsNotificationChannel.poll(record(pendingOutput()))

        assertEquals(NotificationResultType.OK, result.type)
        assertEquals(BUILD, result.output?.buildUrl)
        assertEquals(12, result.output?.buildNumber)
    }

    @Test
    fun `Poll - queue item scheduled without a build URL`() {
        every { jenkinsClient.getQueueItem(QUEUE_ITEM) } returns JenkinsQueueItem(
            cancelled = false,
            executable = JenkinsBuildId(number = 12),
        )
        every { jenkinsClient.getBuild(JOB, 12) } returns null

        val result = jenkinsNotificationChannel.poll(record(pendingOutput()))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals("https://jenkins/folder/job/12", result.output?.buildUrl)
        assertEquals(12, result.output?.buildNumber)
    }

    @Test
    fun `Poll - build polled through the configured URL whatever the root URL Jenkins reports`() {
        val reportedUrl = "https://jenkins-root.example.com/job/folder/job/job/12/"
        every { jenkinsClient.getBuild(JOB, 12) } returns JenkinsBuild(
            id = "12",
            building = true,
            url = reportedUrl,
            result = null,
        )

        val result = jenkinsNotificationChannel.poll(record(pendingOutput(buildNumber = 12, buildUrl = reportedUrl)))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(reportedUrl, result.output?.buildUrl)
        verify(exactly = 1) { jenkinsClient.getBuild(JOB, 12) }
    }

    @Test
    fun `Poll - build still building`() {
        every { jenkinsClient.getBuild(JOB, 12) } returns jenkinsBuild(building = true, result = null)

        val result = jenkinsNotificationChannel.poll(record(pendingOutput(buildNumber = 12, buildUrl = BUILD)))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(BUILD, result.output?.buildUrl)
        verify(exactly = 0) { jenkinsClient.getQueueItem(any()) }
    }

    @Test
    fun `Poll - build successful`() {
        every { jenkinsClient.getBuild(JOB, 12) } returns jenkinsBuild(building = false, result = "SUCCESS")

        val result = jenkinsNotificationChannel.poll(record(pendingOutput(buildNumber = 12, buildUrl = BUILD)))

        assertEquals(NotificationResultType.OK, result.type)
        assertNotNull(result.output) { output ->
            assertEquals("https://jenkins/folder/job", output.jobUrl)
            assertEquals(BUILD, output.buildUrl)
        }
    }

    @Test
    fun `Poll - build failed`() {
        every { jenkinsClient.getBuild(JOB, 12) } returns jenkinsBuild(building = false, result = "FAILURE")

        val result = jenkinsNotificationChannel.poll(record(pendingOutput(buildNumber = 12, buildUrl = BUILD)))

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("Jenkins build at $BUILD was not reported successful.", result.message)
        assertEquals(BUILD, result.output?.buildUrl)
    }

    @Test
    fun `Merge configuration`() {
        val config = newJenkinsNotificationConfig(
            callMode = JenkinsNotificationChannelConfigCallMode.ASYNC,
            parameters = mapOf(
                "TEST" to "1",
                "PROMOTION" to "GOLD"
            )
        )
        val changes = mapOf(
            "parameters" to listOf(
                mapOf(
                    "name" to "PROMOTION",
                    "value" to "PLATINUM",
                ),
                mapOf(
                    "name" to "RELEASE",
                    "value" to "true",
                ),
            )
        ).asJson()
        val merged = jenkinsNotificationChannel.mergeConfig(config, changes)
        assertEquals(
            newJenkinsNotificationConfig(
                callMode = JenkinsNotificationChannelConfigCallMode.ASYNC,
                parameters = mapOf(
                    "TEST" to "1",
                    "PROMOTION" to "PLATINUM",
                    "RELEASE" to "true"
                )
            ),
            merged
        )
    }

    private fun jenkinsBuild(building: Boolean, result: String?) = JenkinsBuild(
        id = "12",
        building = building,
        url = BUILD,
        result = result,
    )

    private fun pendingOutput(buildNumber: Int? = null, buildUrl: String? = null) = JenkinsNotificationChannelOutput(
        jobUrl = "https://jenkins/folder/job",
        job = JOB,
        buildUrl = buildUrl,
        buildNumber = buildNumber,
        parameters = emptyList(),
        queueItemUrl = QUEUE_ITEM,
        polling = NotificationPollingState.start(now = NOW, intervalSeconds = 30, timeoutSeconds = 600),
    )

    private fun record(output: JenkinsNotificationChannelOutput) = NotificationRecord(
        id = "1",
        source = null,
        timestamp = NOW,
        channel = "jenkins",
        channelConfig = newJenkinsNotificationConfig(
            callMode = JenkinsNotificationChannelConfigCallMode.SYNC,
            timeout = 600,
        ).asJson(),
        event = NullNode.instance,
        result = NotificationRecordResult(
            type = NotificationResultType.ASYNC,
            message = null,
            output = output.asJson(),
        ),
    )

    private fun newJenkinsNotificationConfig(
        callMode: JenkinsNotificationChannelConfigCallMode = JenkinsNotificationChannelConfigCallMode.ASYNC,
        parameters: Map<String, String> = emptyMap(),
        timeout: Int = JenkinsNotificationChannelConfig.DEFAULT_TIMEOUT,
    ) = JenkinsNotificationChannelConfig(
        config = jenkinsConfigName,
        job = JOB,
        parameters = parameters.map { (name, value) ->
            JenkinsNotificationChannelConfigParam(name, value)
        },
        callMode = callMode,
        timeout = timeout,
    )

    private fun newPromotionRunEvent(): Event {
        val project = Project.of(NameDescription.nd("project", "")).withId(ID.of(1))
        val branch = Branch.of(project, NameDescription.nd("main", "")).withId(ID.of(10))
        val promotionLevel = PromotionLevel.of(branch, NameDescription.nd(PROMOTION, "")).withId(ID.of(100))
        val build = Build.of(branch, NameDescription.nd("1", ""), Signature.of("test")).withId(ID.of(1000))
        val promotionRun = PromotionRun.of(build, promotionLevel, Signature.of("test"), null).withId(ID.of(10000))
        val event = EventFactoryImpl().newPromotionRun(promotionRun)

        every {
            eventTemplatingService.render(any(), any(), any(), any())
        } answers {
            // Unchanged path
            it.invocation.args.first() as String
        }

        return event
    }

    companion object {
        const val URL = "https://jenkins"
        const val JOB = "folder/job"
        const val PROMOTION = "GOLD"
        const val QUEUE_ITEM = "https://jenkins/queue/item/1234/"
        const val BUILD = "https://jenkins/job/folder/job/job/12/"
        val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 23, 10, 0, 0)
    }

}
