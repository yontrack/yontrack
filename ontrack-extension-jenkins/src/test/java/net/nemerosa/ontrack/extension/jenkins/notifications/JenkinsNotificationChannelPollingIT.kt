package net.nemerosa.ontrack.extension.jenkins.notifications

import net.nemerosa.ontrack.extension.jenkins.JenkinsConfiguration
import net.nemerosa.ontrack.extension.jenkins.JenkinsConfigurationService
import net.nemerosa.ontrack.extension.jenkins.mock.MockJenkinsClients
import net.nemerosa.ontrack.extension.jenkins.mock.MockJenkinsNotificationChannel
import net.nemerosa.ontrack.extension.notifications.AbstractNotificationTestSupport
import net.nemerosa.ontrack.extension.notifications.channels.NotificationChannel
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResultType
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingClock
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingState
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingTime
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecord
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordFilter
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordingService
import net.nemerosa.ontrack.extension.notifications.subscriptions.subscribe
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A `SYNC` Jenkins notification triggers its job once, and finishes in the background (#2157).
 *
 * The polling runs synchronously in the tests, at the end of the processing of the notification,
 * and its time is a fake one: no real wait takes place.
 */
class JenkinsNotificationChannelPollingIT : AbstractNotificationTestSupport() {

    @Autowired
    private lateinit var mockJenkinsNotificationChannel: MockJenkinsNotificationChannel

    @Autowired
    private lateinit var jenkinsNotificationChannel: JenkinsNotificationChannel

    @Autowired
    private lateinit var jenkinsConfigurationService: JenkinsConfigurationService

    @Autowired
    private lateinit var mockJenkinsClients: MockJenkinsClients

    @Autowired
    private lateinit var notificationRecordingService: NotificationRecordingService

    @Autowired
    private lateinit var notificationPollingClock: NotificationPollingClock

    @BeforeEach
    fun init() {
        asAdmin {
            notificationRecordingService.clearAll()
        }
    }

    @Test
    fun `Mock Jenkins build ending in success`() {
        val config = uid("mj-")
        val record = promote(
            channel = mockJenkinsNotificationChannel,
            channelConfig = config(config, mapOf("waiting" to "1500")),
        )
        assertEquals(NotificationResultType.OK, record.result.type, record.result.message)
        val output = record.result.output?.parse<JenkinsNotificationChannelOutput>()
        assertNotNull(output) {
            assertEquals("${MockJenkinsClients.MOCK_URL}/$config/$JOB/1", it.buildUrl)
            assertNotNull(it.queueItemUrl)
        }
        // Triggered once
        assertEquals(1, mockJenkinsClients.findClient(config)?.jobs?.get(JOB)?.builds?.size)
    }

    @Test
    fun `Mock Jenkins build ending in failure`() {
        val config = uid("mj-")
        val record = promote(
            channel = mockJenkinsNotificationChannel,
            channelConfig = config(config, mapOf("waiting" to "1500", "result" to "FAILURE")),
        )
        assertEquals(NotificationResultType.ERROR, record.result.type)
        assertEquals(
            "Jenkins build at ${MockJenkinsClients.MOCK_URL}/$config/$JOB/1 was not reported successful.",
            record.result.message,
        )
    }

    @Test
    fun `Mock Jenkins build timing out`() {
        val config = uid("mj-")
        val record = promote(
            channel = mockJenkinsNotificationChannel,
            channelConfig = config(config, mapOf("waiting" to "60000"), timeout = 30),
        )
        assertEquals(NotificationResultType.ERROR, record.result.type)
        assertEquals("Still pending, timed out after 30 s.", record.result.message)
    }

    @Test
    fun `Jenkins build polled every 30 seconds`() {
        val jenkinsConfig = JenkinsConfiguration(
            name = uid("jc-"),
            url = "https://jenkins",
            user = null,
            password = null,
        )
        asAdmin {
            withDisabledConfigurationTest {
                jenkinsConfigurationService.newConfiguration(jenkinsConfig)
            }
        }
        val start = time.current
        val record = promote(
            channel = jenkinsNotificationChannel,
            // In the dev profile of the tests, the Jenkins client is a mock one
            channelConfig = config(jenkinsConfig.name, mapOf("waiting" to "45000"), timeout = 300),
        )
        assertEquals(NotificationResultType.OK, record.result.type, record.result.message)
        // Polled at once, then after 30 s (building), then after 60 s (done)
        assertEquals(start.plusSeconds(60), time.current)
        val polling = NotificationPollingState.of(record.result.output)
        assertNotNull(polling) {
            assertEquals(30, it.intervalSeconds)
            assertEquals(300, it.timeoutSeconds)
        }
    }

    private val time = FakeTime()

    private fun config(
        config: String,
        parameters: Map<String, String>,
        timeout: Int = JenkinsNotificationChannelConfig.DEFAULT_TIMEOUT,
    ) = JenkinsNotificationChannelConfig(
        config = config,
        job = JOB,
        parameters = parameters.map { (name, value) -> JenkinsNotificationChannelConfigParam(name, value) },
        callMode = JenkinsNotificationChannelConfigCallMode.SYNC,
        timeout = timeout,
    )

    private fun promote(
        channel: NotificationChannel<JenkinsNotificationChannelConfig, JenkinsNotificationChannelOutput>,
        channelConfig: JenkinsNotificationChannelConfig,
    ): NotificationRecord {
        var result: NotificationRecord? = null
        asAdmin {
            project {
                branch {
                    val pl = promotionLevel()
                    eventSubscriptionService.subscribe(
                        name = "Test",
                        channel = channel,
                        channelConfig = channelConfig,
                        projectEntity = pl,
                        keywords = null,
                        origin = "test",
                        contentTemplate = null,
                        EventFactory.NEW_PROMOTION_RUN,
                    )
                    val build = build()
                    notificationPollingClock.withTime(time) {
                        build.promote(pl)
                    }
                    result = notificationRecordingService.filter(
                        NotificationRecordFilter(channel = channel.type)
                    ).pageItems.firstOrNull()
                }
            }
        }
        return assertNotNull(result, "Notification recorded").also {
            assertTrue(it.result.type != NotificationResultType.ASYNC, "Notification finished")
        }
    }

    private class FakeTime : NotificationPollingTime {
        @Volatile
        var current: LocalDateTime = LocalDateTime.of(2026, 12, 23, 10, 0, 0)

        override fun now(): LocalDateTime = current

        @Synchronized
        override fun sleep(duration: Duration) {
            current = current.plus(duration)
        }
    }

    companion object {
        private const val JOB = "folder/pipeline"
    }
}
