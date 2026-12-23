package net.nemerosa.ontrack.extension.github.notifications

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.verify
import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.github.AbstractGitHubTestSupport
import net.nemerosa.ontrack.extension.github.client.GitHubWorkflowDispatch
import net.nemerosa.ontrack.extension.github.client.WorkflowRun
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResultType
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingClock
import net.nemerosa.ontrack.extension.notifications.polling.NotificationPollingTime
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecord
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordFilter
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordingService
import net.nemerosa.ontrack.extension.notifications.subscriptions.EventSubscriptionService
import net.nemerosa.ontrack.extension.notifications.subscriptions.subscribe
import net.nemerosa.ontrack.extension.queue.QueueNoAsync
import net.nemerosa.ontrack.it.AsAdminTest
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.model.structure.PromotionLevel
import net.nemerosa.ontrack.model.structure.toProjectEntityID
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.ContextConfiguration
import java.time.Duration
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * SYNC call mode of the GitHub workflow channel, waited for in the background (#2157), against a mocked
 * GitHub, and with a fake time: the polls run in place and do not wait.
 */
@QueueNoAsync
@ContextConfiguration(classes = [GitHubWorkflowNotificationChannelPollingITMockConfig::class])
class GitHubWorkflowNotificationChannelPollingIT : AbstractGitHubTestSupport() {

    @Autowired
    private lateinit var eventSubscriptionService: EventSubscriptionService

    @Autowired
    private lateinit var gitHubWorkflowNotificationChannel: GitHubWorkflowNotificationChannel

    @Autowired
    private lateinit var notificationRecordingService: NotificationRecordingService

    @Autowired
    private lateinit var notificationPollingClock: NotificationPollingClock

    private val client = GitHubWorkflowNotificationChannelPollingITMockConfig.client

    @BeforeEach
    fun init() {
        clearMocks(client)
    }

    @Test
    @AsAdminTest
    fun `Sync workflow ending successfully`() {
        every { client.dispatchWorkflowRun(any(), any(), any(), any(), any()) } returns
                GitHubWorkflowDispatch(runId = 100L, id = null)
        every { client.getWorkflowRun(any(), 100L) } returnsMany listOf(
            run("queued", null),
            run("in_progress", null),
            run("completed", "success"),
        )

        val record = notify(timeoutSeconds = 120)

        assertEquals(NotificationResultType.OK, record.result.type)
        assertNotNull(record.result.output) {
            val output = it.parse<GitHubWorkflowNotificationChannelOutput>()
            assertEquals(100L, output.workflowRunId)
        }
        verify(exactly = 1) { client.dispatchWorkflowRun(any(), any(), any(), any(), any()) }
        verify(exactly = 3) { client.getWorkflowRun(any(), 100L) }
    }

    @Test
    @AsAdminTest
    fun `Sync workflow whose run is found while polling`() {
        every { client.dispatchWorkflowRun(any(), any(), any(), any(), any()) } returns
                GitHubWorkflowDispatch(runId = null, id = "uuid")
        every { client.findWorkflowRun(any(), any(), any(), "uuid") } returnsMany listOf(null, 100L)
        every { client.getWorkflowRun(any(), 100L) } returns run("completed", "success")

        val record = notify(timeoutSeconds = 120)

        assertEquals(NotificationResultType.OK, record.result.type)
        assertNotNull(record.result.output) {
            val output = it.parse<GitHubWorkflowNotificationChannelOutput>()
            assertEquals(100L, output.workflowRunId)
        }
        verify(exactly = 2) { client.findWorkflowRun(any(), any(), any(), "uuid") }
    }

    @Test
    @AsAdminTest
    fun `Sync workflow ending in failure`() {
        every { client.dispatchWorkflowRun(any(), any(), any(), any(), any()) } returns
                GitHubWorkflowDispatch(runId = 100L, id = null)
        every { client.getWorkflowRun(any(), 100L) } returnsMany listOf(
            run("in_progress", null),
            run("completed", "failure"),
        )

        val record = notify(timeoutSeconds = 120)

        assertEquals(NotificationResultType.ERROR, record.result.type)
        assertEquals("GitHub workflow run was not reported successful.", record.result.message)
    }

    @Test
    @AsAdminTest
    fun `Sync workflow timing out`() {
        every { client.dispatchWorkflowRun(any(), any(), any(), any(), any()) } returns
                GitHubWorkflowDispatch(runId = 100L, id = null)
        every { client.getWorkflowRun(any(), 100L) } returns run("in_progress", null)

        val record = notify(timeoutSeconds = 30)

        assertEquals(NotificationResultType.ERROR, record.result.type)
        assertEquals("Still pending, timed out after 30 s.", record.result.message)
        // Polls at 10 s, 20 s and 30 s at most
        verify(atMost = 3) { client.getWorkflowRun(any(), 100L) }
    }

    /**
     * Notifies a promotion through the channel in SYNC mode, and returns its final record.
     */
    @OptIn(ExperimentalTime::class)
    private fun notify(timeoutSeconds: Int): NotificationRecord {
        val gitHubConfiguration = gitHubConfiguration()
        var record: NotificationRecord? = null
        notificationPollingClock.withTime(FakeTime()) {
            project {
                branch {
                    val gold = promotionLevel("GOLD")
                    subscribe(gold, gitHubConfiguration.name, timeoutSeconds)
                    build {
                        promote(gold)
                    }
                    waitUntil(message = "Notification over", timeout = 30.seconds) {
                        record = findRecord(gold)?.takeIf { it.result.type != NotificationResultType.ASYNC }
                        record != null
                    }
                }
            }
        }
        return record ?: error("No record")
    }

    private fun subscribe(gold: PromotionLevel, configName: String, timeoutSeconds: Int) {
        eventSubscriptionService.subscribe(
            name = "On GOLD",
            channel = gitHubWorkflowNotificationChannel,
            channelConfig = GitHubWorkflowNotificationChannelConfig(
                config = configName,
                owner = "yontrack",
                repository = "yontrack",
                workflowId = "main.yml",
                reference = "main",
                callMode = GitHubWorkflowNotificationChannelConfigCallMode.SYNC,
                timeoutSeconds = timeoutSeconds,
            ),
            projectEntity = gold,
            keywords = null,
            origin = "test",
            contentTemplate = null,
            EventFactory.NEW_PROMOTION_RUN,
        )
    }

    private fun findRecord(gold: PromotionLevel): NotificationRecord? =
        notificationRecordingService.filter(
            filter = NotificationRecordFilter(
                eventEntityId = gold.toProjectEntityID(),
            )
        ).pageItems.firstOrNull()

    private fun run(status: String, conclusion: String?) = WorkflowRun(
        id = 100L,
        headBranch = "main",
        status = status,
        conclusion = conclusion,
    )

    /**
     * Time which moves only when sleeping.
     */
    private class FakeTime : NotificationPollingTime {
        @Volatile
        private var now: LocalDateTime = Time.now()

        override fun now(): LocalDateTime = now

        override fun sleep(duration: Duration) {
            now = now.plus(duration)
        }
    }

}
