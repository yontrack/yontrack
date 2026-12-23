package net.nemerosa.ontrack.extension.bitbucket.cloud.notifications

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.bitbucket.cloud.AbstractBitbucketCloudTestSupport
import net.nemerosa.ontrack.extension.bitbucket.cloud.bitbucketCloudTestConfigMock
import net.nemerosa.ontrack.extension.bitbucket.cloud.mock.MockBitbucketPipelineRun
import net.nemerosa.ontrack.extension.bitbucket.cloud.mock.MockBitbucketPipelinesRecorder
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResultType
import net.nemerosa.ontrack.extension.notifications.model.Notification
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingClock
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingTime
import net.nemerosa.ontrack.extension.notifications.processing.NotificationProcessingService
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecord
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordingService
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.test.TestUtils.uid
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The `SYNC` mode of the `bitbucket-pipelines` channel, through its `mock-bitbucket-pipelines` twin: the
 * pipeline is triggered once, and the record is finished in the background (#2157).
 *
 * The polling runs in place in the integration tests, on a time which only moves when it sleeps.
 */
@AsAdminTest
class BitbucketPipelinesNotificationChannelPollingIT : AbstractBitbucketCloudTestSupport() {

    @Autowired
    private lateinit var notificationProcessingService: NotificationProcessingService

    @Autowired
    private lateinit var notificationRecordingService: NotificationRecordingService

    @Autowired
    private lateinit var mockBitbucketPipelinesRecorder: MockBitbucketPipelinesRecorder

    @Autowired
    private lateinit var clock: NotificationPollingClock

    @Autowired
    private lateinit var eventFactory: EventFactory

    private class FakeTime : NotificationPollingTime {
        var now: LocalDateTime = Time.now()
        val sleeps = mutableListOf<Duration>()
        override fun now(): LocalDateTime = now
        override fun sleep(duration: Duration) {
            sleeps += duration
            now = now.plus(duration)
        }
    }

    @Test
    fun `Sync pipeline succeeding after some time`() {
        val (returned, record, time) = process(
            variables = mapOf(MockBitbucketPipelineRun.VAR_DURATION_SECONDS to "15"),
        )
        assertEquals(NotificationResultType.ASYNC, returned, "Publication returns at once")
        assertEquals(NotificationResultType.OK, record.result.type, record.result.message)
        val output = record.result.output?.parse<BitbucketPipelinesNotificationChannelOutput>()
        assertEquals("SUCCESSFUL", output?.state)
        // Polls at 0, 10 and 20 seconds
        assertEquals(listOf(Duration.ofSeconds(10), Duration.ofSeconds(10)), time.sleeps)
    }

    @Test
    fun `Sync pipeline failing`() {
        val (_, record, _) = process(
            variables = mapOf(MockBitbucketPipelineRun.VAR_RESULT to "FAILED"),
        )
        assertEquals(NotificationResultType.ERROR, record.result.type)
        val output = record.result.output?.parse<BitbucketPipelinesNotificationChannelOutput>()
        assertEquals("FAILED", output?.state)
        assertEquals("Bitbucket pipeline ${output?.url} completed with state FAILED.", record.result.message)
    }

    @Test
    fun `Sync pipeline not completing in time`() {
        val (_, record, _) = process(
            variables = mapOf(MockBitbucketPipelineRun.VAR_DURATION_SECONDS to "120"),
            timeoutSeconds = 30,
        )
        assertEquals(NotificationResultType.ERROR, record.result.type)
        assertEquals("Still pending, timed out after 30 s.", record.result.message)
        val output = record.result.output?.parse<BitbucketPipelinesNotificationChannelOutput>()
        assertEquals("IN_PROGRESS", output?.state)
    }

    private fun process(
        variables: Map<String, String>,
        timeoutSeconds: Int = 60,
    ): Triple<NotificationResultType?, NotificationRecord, FakeTime> {
        val configuration = bitbucketCloudTestConfigMock()
        withDisabledConfigurationTest {
            bitbucketCloudConfigurationService.newConfiguration(configuration)
        }
        val repository = uid("r-")
        val time = FakeTime()
        var result: Triple<NotificationResultType?, NotificationRecord, FakeTime>? = null
        project {
            val processed = clock.withTime(time) {
                notificationProcessingService.process(
                    item = Notification(
                        source = null,
                        channel = "mock-bitbucket-pipelines",
                        channelConfig = BitbucketPipelinesNotificationChannelConfig(
                            config = configuration.name,
                            workspace = "ws",
                            repository = repository,
                            branch = "main",
                            variables = variables.map { (name, value) ->
                                BitbucketPipelinesNotificationChannelConfigVariable(name, value)
                            },
                            callMode = BitbucketPipelinesNotificationChannelConfigCallMode.SYNC,
                            timeoutSeconds = timeoutSeconds,
                        ).asJson(),
                        event = eventFactory.newProject(this),
                        template = null,
                    ),
                    context = emptyMap(),
                ) { _, _ -> }
            }
            assertNotNull(processed) {
                val record = notificationRecordingService.findRecordById(it.recordId)
                assertNotNull(record, "Record found")
                result = Triple(it.result?.type, record, time)
            }
        }
        assertEquals(
            1,
            mockBitbucketPipelinesRecorder.findRuns(configuration.name, "ws", repository).size,
            "Triggered once"
        )
        return result ?: error("No result")
    }
}
