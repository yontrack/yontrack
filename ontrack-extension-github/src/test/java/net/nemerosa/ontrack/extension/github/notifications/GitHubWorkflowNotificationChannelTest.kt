package net.nemerosa.ontrack.extension.github.notifications

import io.mockk.every
import io.mockk.verify
import io.mockk.mockk
import net.nemerosa.ontrack.extension.github.client.GitHubWorkflowDispatch
import net.nemerosa.ontrack.extension.github.client.OntrackGitHubClient
import net.nemerosa.ontrack.extension.github.client.OntrackGitHubClientFactory
import net.nemerosa.ontrack.extension.github.client.WorkflowRun
import net.nemerosa.ontrack.extension.github.model.GitHubEngineConfiguration
import net.nemerosa.ontrack.extension.github.service.GitHubConfigurationService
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
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import tools.jackson.databind.node.NullNode
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GitHubWorkflowNotificationChannelTest {

    private lateinit var ontrackGitHubClientFactory: OntrackGitHubClientFactory
    private lateinit var ontrackGitHubClient: OntrackGitHubClient

    private lateinit var gitHubWorkflowNotificationChannel: GitHubWorkflowNotificationChannel

    private lateinit var eventTemplatingService: EventTemplatingService

    private lateinit var gitHubConfigName: String
    private lateinit var gitHubConfig: GitHubEngineConfiguration
    private lateinit var gitHubConfigurationService: GitHubConfigurationService

    private val fakeTime = object : NotificationPollingTime {
        override fun now(): LocalDateTime = NOW
        override fun sleep(duration: Duration) = error("No sleep when polling")
    }

    @BeforeEach
    fun init() {
        gitHubConfigName = uid("gh-")
        gitHubConfig = GitHubEngineConfiguration(
            name = gitHubConfigName,
            url = URL,
            user = "someuser",
            password = "somepassword",
            workflowSendId = true,
        )

        gitHubConfigurationService = mockk()
        every { gitHubConfigurationService.findConfiguration(gitHubConfigName) } returns gitHubConfig

        ontrackGitHubClient = mockk()

        ontrackGitHubClientFactory = mockk()
        every { ontrackGitHubClientFactory.create(gitHubConfig) } returns ontrackGitHubClient

        eventTemplatingService = mockk()

        gitHubWorkflowNotificationChannel = GitHubWorkflowNotificationChannel(
            gitHubConfigurationService = gitHubConfigurationService,
            ontrackGitHubClientFactory = ontrackGitHubClientFactory,
            eventTemplatingService = eventTemplatingService,
            clock = NotificationPollingClock().apply { time = fakeTime },
        )
    }

    @Test
    fun `Async job successfully launched`() {
        val config = newGitHubWorkflowNotificationConfig()
        val event = newPromotionRunEvent()

        every {
            ontrackGitHubClient.launchWorkflowRun(
                repository = "$OWNER/$REPOSITORY",
                workflow = WORKFLOW,
                branch = REFERENCE,
                inputs = emptyMap(),
                sendId = true,
                retries = 10,
                retriesDelaySeconds = 10,
            )
        } returns 100L

        val result = gitHubWorkflowNotificationChannel.publish(
            recordId = "1",
            config = config,
            event = event,
            context = emptyMap(),
            template = null,
        ) { it }

        assertEquals(NotificationResultType.OK, result.type)
    }

    @Test
    fun `Async job with parameters successfully queued`() {
        val config = newGitHubWorkflowNotificationConfig(
            inputs = mapOf(
                "PROMOTION" to PROMOTION
            )
        )
        val event = newPromotionRunEvent()

        every {
            ontrackGitHubClient.launchWorkflowRun(
                repository = "$OWNER/$REPOSITORY",
                workflow = WORKFLOW,
                branch = REFERENCE,
                inputs = mapOf(
                    "PROMOTION" to PROMOTION
                ),
                sendId = true,
                retries = 10,
                retriesDelaySeconds = 10,
            )
        } returns 100L

        val result = gitHubWorkflowNotificationChannel.publish(
            recordId = "1",
            config = config,
            event = event,
            context = emptyMap(),
            template = null,
        ) { it }

        assertEquals(NotificationResultType.OK, result.type)
    }

    @Test
    fun `Sending the ID defaults to the GitHub configuration`() {
        useGitHubConfig(workflowSendId = false)
        every { ontrackGitHubClient.launchWorkflowRun(any(), any(), any(), any(), any(), any(), any()) } returns 100L

        gitHubWorkflowNotificationChannel.publish(
            recordId = "1",
            config = newGitHubWorkflowNotificationConfig(),
            event = newPromotionRunEvent(),
            context = emptyMap(),
            template = null,
        ) { it }

        verify { ontrackGitHubClient.launchWorkflowRun(any(), any(), any(), any(), sendId = false, any(), any()) }
    }

    @Test
    fun `Sending the ID in the channel config overrides the GitHub configuration`() {
        useGitHubConfig(workflowSendId = false)
        every { ontrackGitHubClient.launchWorkflowRun(any(), any(), any(), any(), any(), any(), any()) } returns 100L

        gitHubWorkflowNotificationChannel.publish(
            recordId = "1",
            config = newGitHubWorkflowNotificationConfig(sendId = true),
            event = newPromotionRunEvent(),
            context = emptyMap(),
            template = null,
        ) { it }

        verify { ontrackGitHubClient.launchWorkflowRun(any(), any(), any(), any(), sendId = true, any(), any()) }
    }

    @Test
    fun `Not sending the ID in the channel config overrides the GitHub configuration`() {
        every { ontrackGitHubClient.launchWorkflowRun(any(), any(), any(), any(), any(), any(), any()) } returns 100L

        gitHubWorkflowNotificationChannel.publish(
            recordId = "1",
            config = newGitHubWorkflowNotificationConfig(sendId = false),
            event = newPromotionRunEvent(),
            context = emptyMap(),
            template = null,
        ) { it }

        verify { ontrackGitHubClient.launchWorkflowRun(any(), any(), any(), any(), sendId = false, any(), any()) }
    }

    @Test
    fun `Async job not successfully launched`() {
        val config = newGitHubWorkflowNotificationConfig()
        val event = newPromotionRunEvent()

        every {
            ontrackGitHubClient.launchWorkflowRun(
                repository = "$OWNER/$REPOSITORY",
                workflow = WORKFLOW,
                branch = REFERENCE,
                inputs = emptyMap(),
                sendId = true,
                retries = 10,
                retriesDelaySeconds = 10,
            )
        } throws TimeoutException("Timeout")

        val result = gitHubWorkflowNotificationChannel.publish(
            recordId = "1",
            config = config,
            event = event,
            context = emptyMap(),
            template = null,
        ) { it }

        assertEquals(NotificationResultType.ERROR, result.type)
    }

    @Test
    fun `Sync job launched once and waited for in the background`() {
        val config = newGitHubWorkflowNotificationConfig(
            callMode = GitHubWorkflowNotificationChannelConfigCallMode.SYNC,
            timeoutSeconds = 120,
        )
        val event = newPromotionRunEvent()

        every {
            ontrackGitHubClient.dispatchWorkflowRun(
                repository = "$OWNER/$REPOSITORY",
                workflow = WORKFLOW,
                branch = REFERENCE,
                inputs = emptyMap(),
                sendId = true,
            )
        } returns GitHubWorkflowDispatch(runId = 100L, id = "uuid")

        val result = gitHubWorkflowNotificationChannel.publish(
            recordId = "1",
            config = config,
            event = event,
            context = emptyMap(),
            template = null,
        ) { it }

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertNotNull(result.output) { output ->
            assertEquals("https://github.com", output.url)
            assertEquals(OWNER, output.owner)
            assertEquals(REPOSITORY, output.repository)
            assertEquals(WORKFLOW, output.workflowId)
            assertEquals(REFERENCE, output.reference)
            assertEquals(100L, output.workflowRunId)
            assertEquals("uuid", output.workflowRunLookupId)
            assertEquals(
                NotificationPollingState(
                    intervalSeconds = 10,
                    timeoutSeconds = 120,
                    deadline = NOW.plusSeconds(120),
                    nextPollAt = NOW.plusSeconds(10),
                ),
                output.polling
            )
        }

        verify(exactly = 1) { ontrackGitHubClient.dispatchWorkflowRun(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { ontrackGitHubClient.launchWorkflowRun(any(), any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { ontrackGitHubClient.waitUntilWorkflowRun(any(), any(), any(), any()) }
        verify(exactly = 0) { ontrackGitHubClient.getWorkflowRun(any(), any()) }
    }

    @Test
    fun `Sync job whose run is not returned by GitHub`() {
        every {
            ontrackGitHubClient.dispatchWorkflowRun(any(), any(), any(), any(), any())
        } returns GitHubWorkflowDispatch(runId = null, id = "uuid")

        val result = gitHubWorkflowNotificationChannel.publish(
            recordId = "1",
            config = newGitHubWorkflowNotificationConfig(callMode = GitHubWorkflowNotificationChannelConfigCallMode.SYNC),
            event = newPromotionRunEvent(),
            context = emptyMap(),
            template = null,
        ) { it }

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertNotNull(result.output) { output ->
            assertNull(output.workflowRunId)
            assertEquals("uuid", output.workflowRunLookupId)
            assertNotNull(output.polling)
        }
    }

    @Test
    fun `Sync job not launched`() {
        every {
            ontrackGitHubClient.dispatchWorkflowRun(any(), any(), any(), any(), any())
        } throws RuntimeException("Dispatch failed")

        val result = gitHubWorkflowNotificationChannel.publish(
            recordId = "1",
            config = newGitHubWorkflowNotificationConfig(callMode = GitHubWorkflowNotificationChannelConfigCallMode.SYNC),
            event = newPromotionRunEvent(),
            context = emptyMap(),
            template = null,
        ) { it }

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("Dispatch failed", result.message)
        assertNotNull(result.output) { output ->
            assertNull(output.workflowRunId)
            assertNull(output.polling)
        }
    }

    @Test
    fun `Poll of a run still in progress`() {
        every { ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100) } returns run("in_progress", null)

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = 100))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(100L, result.output?.workflowRunId)
        verify(exactly = 1) { ontrackGitHubClient.getWorkflowRun(any(), any()) }
    }

    @Test
    fun `Poll of a successful run`() {
        every { ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100) } returns run("completed", "success")

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = 100))

        assertEquals(NotificationResultType.OK, result.type)
        assertNotNull(result.output) { output ->
            assertEquals(OWNER, output.owner)
            assertEquals(REPOSITORY, output.repository)
            assertEquals(100L, output.workflowRunId)
        }
    }

    @Test
    fun `Poll of a failed run`() {
        every { ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100) } returns run("completed", "failure")

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = 100))

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("GitHub workflow run was not reported successful.", result.message)
        assertEquals(100L, result.output?.workflowRunId)
    }

    @Test
    fun `Poll finding the run first`() {
        every {
            ontrackGitHubClient.findWorkflowRun("$OWNER/$REPOSITORY", WORKFLOW, REFERENCE, "uuid")
        } returns 100L
        every { ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100) } returns run("completed", "success")

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = null))

        assertEquals(NotificationResultType.OK, result.type)
        assertEquals(100L, result.output?.workflowRunId)
        verify(exactly = 1) { ontrackGitHubClient.findWorkflowRun(any(), any(), any(), any()) }
    }

    @Test
    fun `Poll not finding the run yet`() {
        every {
            ontrackGitHubClient.findWorkflowRun("$OWNER/$REPOSITORY", WORKFLOW, REFERENCE, "uuid")
        } returns null

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = null))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertNull(result.output?.workflowRunId)
        assertEquals(1, result.output?.workflowRunLookupAttempts)
        verify(exactly = 0) { ontrackGitHubClient.getWorkflowRun(any(), any()) }
    }

    @Test
    fun `Poll counting the lookups of the run`() {
        every {
            ontrackGitHubClient.findWorkflowRun("$OWNER/$REPOSITORY", WORKFLOW, REFERENCE, "uuid")
        } returns null

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = null, lookupAttempts = 5))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(6, result.output?.workflowRunLookupAttempts)
    }

    @Test
    fun `Poll not finding the run after the last lookup ends in error`() {
        every {
            ontrackGitHubClient.findWorkflowRun("$OWNER/$REPOSITORY", WORKFLOW, REFERENCE, "uuid")
        } returns null

        val result = gitHubWorkflowNotificationChannel.poll(
            pendingRecord(
                workflowRunId = null,
                lookupAttempts = GitHubWorkflowNotificationChannel.MAX_RUN_LOOKUP_ATTEMPTS - 1
            )
        )

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals(
            "Could not find the run of workflow $OWNER/$REPOSITORY/$WORKFLOW on branch $REFERENCE in time",
            result.message
        )
        assertEquals(GitHubWorkflowNotificationChannel.MAX_RUN_LOOKUP_ATTEMPTS, result.output?.workflowRunLookupAttempts)
    }

    @Test
    fun `Poll failing on the last lookup ends in error`() {
        every {
            ontrackGitHubClient.findWorkflowRun("$OWNER/$REPOSITORY", WORKFLOW, REFERENCE, "uuid")
        } throws HttpServerErrorException(HttpStatus.BAD_GATEWAY)

        val result = gitHubWorkflowNotificationChannel.poll(
            pendingRecord(
                workflowRunId = null,
                lookupAttempts = GitHubWorkflowNotificationChannel.MAX_RUN_LOOKUP_ATTEMPTS - 1
            )
        )

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals(
            "Could not find the run of workflow $OWNER/$REPOSITORY/$WORKFLOW on branch $REFERENCE in time",
            result.message
        )
    }

    @Test
    fun `Poll finding the run on the last lookup`() {
        every {
            ontrackGitHubClient.findWorkflowRun("$OWNER/$REPOSITORY", WORKFLOW, REFERENCE, "uuid")
        } returns 100L
        every { ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100) } returns run("in_progress", null)

        val result = gitHubWorkflowNotificationChannel.poll(
            pendingRecord(
                workflowRunId = null,
                lookupAttempts = GitHubWorkflowNotificationChannel.MAX_RUN_LOOKUP_ATTEMPTS - 1
            )
        )

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(100L, result.output?.workflowRunId)
    }

    @Test
    fun `Poll without any way to find the run`() {
        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = null, lookupId = null))

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("GitHub workflow run cannot be found.", result.message)
    }

    @Test
    fun `Poll on a transient error stays pending`() {
        every {
            ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100)
        } throws HttpServerErrorException(HttpStatus.BAD_GATEWAY)

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = 100))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(100L, result.output?.workflowRunId)
    }

    @Test
    fun `Poll keeps the run found before a transient error`() {
        every {
            ontrackGitHubClient.findWorkflowRun("$OWNER/$REPOSITORY", WORKFLOW, REFERENCE, "uuid")
        } returns 100L
        every {
            ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100)
        } throws HttpServerErrorException(HttpStatus.BAD_GATEWAY)

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = null))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(100L, result.output?.workflowRunId)
    }

    @Test
    fun `Poll on a client error ends in error`() {
        every {
            ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100)
        } throws HttpClientErrorException(HttpStatus.FORBIDDEN)

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = 100))

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals(100L, result.output?.workflowRunId)
    }

    @Test
    fun `Poll on a 429 stays pending`() {
        every {
            ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100)
        } throws HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS)

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = 100))

        assertEquals(NotificationResultType.ASYNC, result.type)
    }

    @Test
    fun `Poll on a 403 for an exhausted rate limit stays pending`() {
        every {
            ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100)
        } throws rateLimited403("x-ratelimit-remaining", "0")

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = 100))

        assertEquals(NotificationResultType.ASYNC, result.type)
    }

    @Test
    fun `Poll on a 403 with a retry-after header stays pending`() {
        every {
            ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100)
        } throws rateLimited403("retry-after", "60")

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = 100))

        assertEquals(NotificationResultType.ASYNC, result.type)
    }

    @Test
    fun `Poll of the lookup on a 429 stays pending`() {
        every {
            ontrackGitHubClient.findWorkflowRun("$OWNER/$REPOSITORY", WORKFLOW, REFERENCE, "uuid")
        } throws HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS)

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = null))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(1, result.output?.workflowRunLookupAttempts)
    }

    @Test
    fun `Poll on a 403 with remaining rate limit ends in error`() {
        every {
            ontrackGitHubClient.getWorkflowRun("$OWNER/$REPOSITORY", 100)
        } throws rateLimited403("x-ratelimit-remaining", "10")

        val result = gitHubWorkflowNotificationChannel.poll(pendingRecord(workflowRunId = 100))

        assertEquals(NotificationResultType.ERROR, result.type)
    }

    private fun rateLimited403(header: String, value: String) = HttpClientErrorException.create(
        HttpStatus.FORBIDDEN,
        "Forbidden",
        HttpHeaders().apply { set(header, value) },
        ByteArray(0),
        null,
    )

    private fun run(status: String, conclusion: String?) = WorkflowRun(
        id = 100,
        headBranch = REFERENCE,
        status = status,
        conclusion = conclusion,
    )

    private fun pendingRecord(
        workflowRunId: Long?,
        lookupId: String? = "uuid",
        lookupAttempts: Int = 0,
    ) = NotificationRecord(
        id = "1",
        source = null,
        timestamp = NOW,
        channel = "github-workflow",
        channelConfig = newGitHubWorkflowNotificationConfig(
            callMode = GitHubWorkflowNotificationChannelConfigCallMode.SYNC,
        ).asJson(),
        event = NullNode.instance,
        result = NotificationRecordResult(
            type = NotificationResultType.ASYNC,
            message = null,
            output = GitHubWorkflowNotificationChannelOutput(
                url = URL,
                owner = OWNER,
                repository = REPOSITORY,
                workflowId = WORKFLOW,
                reference = REFERENCE,
                workflowRunId = workflowRunId,
                workflowRunLookupId = lookupId,
                workflowRunLookupAttempts = lookupAttempts,
                polling = NotificationPollingState.start(
                    now = NOW,
                    intervalSeconds = 10,
                    timeoutSeconds = 30,
                ),
            ).asJson(),
        ),
    )

    private fun newGitHubWorkflowNotificationConfig(
        callMode: GitHubWorkflowNotificationChannelConfigCallMode = GitHubWorkflowNotificationChannelConfigCallMode.ASYNC,
        inputs: Map<String, String> = emptyMap(),
        sendId: Boolean? = null,
        timeoutSeconds: Int = GitHubWorkflowNotificationChannelConfig.DEFAULT_TIMEOUT_SECONDS,
    ) = GitHubWorkflowNotificationChannelConfig(
        config = gitHubConfigName,
        owner = OWNER,
        repository = REPOSITORY,
        workflowId = WORKFLOW,
        reference = REFERENCE,
        inputs = inputs.map { (name, value) ->
            GitHubWorkflowNotificationChannelConfigInput(name, value)
        },
        callMode = callMode,
        timeoutSeconds = timeoutSeconds,
        sendId = sendId,
    )

    private fun useGitHubConfig(workflowSendId: Boolean) {
        gitHubConfig = GitHubEngineConfiguration(
            name = gitHubConfigName,
            url = URL,
            user = "someuser",
            password = "somepassword",
            workflowSendId = workflowSendId,
        )
        every { gitHubConfigurationService.findConfiguration(gitHubConfigName) } returns gitHubConfig
        every { ontrackGitHubClientFactory.create(gitHubConfig) } returns ontrackGitHubClient
    }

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
        const val URL = "https://github.com"
        const val OWNER = "yontrack"
        const val REPOSITORY = "yontrack"
        const val WORKFLOW = "main.yml"
        const val REFERENCE = "main"
        const val PROMOTION = "GOLD"
        val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 23, 12, 0)
    }

}