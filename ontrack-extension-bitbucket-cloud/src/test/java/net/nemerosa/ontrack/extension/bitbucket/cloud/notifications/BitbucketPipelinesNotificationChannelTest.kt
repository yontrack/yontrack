package net.nemerosa.ontrack.extension.bitbucket.cloud.notifications

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.nemerosa.ontrack.extension.bitbucket.cloud.configuration.BitbucketCloudAuthType
import net.nemerosa.ontrack.extension.bitbucket.cloud.configuration.BitbucketCloudConfiguration
import net.nemerosa.ontrack.extension.bitbucket.cloud.configuration.BitbucketCloudConfigurationService
import net.nemerosa.ontrack.extension.bitbucket.cloud.pipelines.BitbucketPipelineStatus
import net.nemerosa.ontrack.extension.bitbucket.cloud.pipelines.BitbucketPipelineTrigger
import net.nemerosa.ontrack.extension.bitbucket.cloud.pipelines.BitbucketPipelinesService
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
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException
import tools.jackson.databind.node.NullNode
import java.time.Duration
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class BitbucketPipelinesNotificationChannelTest {

    private val configuration = BitbucketCloudConfiguration(
        name = "bbc",
        authType = BitbucketCloudAuthType.ACCESS_TOKEN,
        token = "token",
    )

    private val configurationService = mockk<BitbucketCloudConfigurationService>().apply {
        every { findConfiguration("bbc") } returns configuration
        every { findConfiguration("unknown") } returns null
    }

    private val service = mockk<BitbucketPipelinesService>()

    /**
     * Renders `${promotionLevel}` as the promotion name, leaves anything else unchanged.
     */
    private val eventTemplatingService = mockk<EventTemplatingService>().apply {
        every { render(any(), any(), any(), any()) } answers {
            (firstArg() as String).replace("\${promotionLevel}", PROMOTION)
        }
    }

    private val now = LocalDateTime.of(2026, 12, 23, 10, 0)

    private val clock = NotificationPollingClock().apply {
        time = object : NotificationPollingTime {
            override fun now(): LocalDateTime = this@BitbucketPipelinesNotificationChannelTest.now
            override fun sleep(duration: Duration) {}
        }
    }

    private val channel = BitbucketPipelinesNotificationChannel(
        bitbucketCloudConfigurationService = configurationService,
        eventTemplatingService = eventTemplatingService,
        bitbucketPipelinesService = service,
        clock = clock,
    )

    private val trigger = BitbucketPipelineTrigger(
        uuid = "{p-1}",
        buildNumber = 42,
        url = "https://bitbucket.org/ws/repo/pipelines/results/42",
    )

    private fun status(state: String, completed: Boolean) = BitbucketPipelineStatus(
        uuid = trigger.uuid,
        buildNumber = trigger.buildNumber,
        url = trigger.url,
        state = state,
        completed = completed,
    )

    private fun config(
        callMode: BitbucketPipelinesNotificationChannelConfigCallMode = BitbucketPipelinesNotificationChannelConfigCallMode.ASYNC,
        pipeline: String? = "yontrack-echo",
        variables: Map<String, String> = emptyMap(),
        workspace: String = "ws",
        branch: String = "main",
    ) = BitbucketPipelinesNotificationChannelConfig(
        config = "bbc",
        workspace = workspace,
        repository = "repo",
        branch = branch,
        pipeline = pipeline,
        variables = variables.map { (name, value) -> BitbucketPipelinesNotificationChannelConfigVariable(name, value) },
        callMode = callMode,
        timeoutSeconds = 60,
    )

    private fun expectTrigger(
        workspace: String = "ws",
        branch: String = "main",
        pipeline: String? = "yontrack-echo",
        variables: Map<String, String> = emptyMap(),
    ) {
        every {
            service.trigger(configuration, workspace, "repo", branch, pipeline, variables)
        } returns trigger
    }

    private fun expectStatus(status: BitbucketPipelineStatus, workspace: String = "ws") {
        every { service.getStatus(configuration, workspace, "repo", "{p-1}") } returns status
    }

    /**
     * Record of a notification whose pipeline has been triggered, as the poller sees it.
     */
    private fun record(
        output: BitbucketPipelinesNotificationChannelOutput = BitbucketPipelinesNotificationChannelOutput(
            workspace = "ws",
            repository = "repo",
            branch = "main",
            pipeline = "yontrack-echo",
            uuid = trigger.uuid,
            buildNumber = trigger.buildNumber,
            url = trigger.url,
            polling = NotificationPollingState.start(now, intervalSeconds = 10, timeoutSeconds = 60),
        ),
        config: BitbucketPipelinesNotificationChannelConfig = config(callMode = BitbucketPipelinesNotificationChannelConfigCallMode.SYNC),
    ) = NotificationRecord(
        id = "1",
        source = null,
        timestamp = now,
        channel = channel.type,
        channelConfig = config.asJson(),
        event = NullNode.instance,
        result = NotificationRecordResult(
            type = NotificationResultType.ASYNC,
            message = null,
            output = output.asJson(),
        ),
    )

    private fun publish(config: BitbucketPipelinesNotificationChannelConfig) =
        mutableListOf<BitbucketPipelinesNotificationChannelOutput>().let { progress ->
            channel.publish(
                recordId = "1",
                config = config,
                event = promotionRunEvent(),
                context = emptyMap(),
                template = null,
            ) {
                progress += it
                it
            } to progress
        }

    @Test
    fun `Async pipeline triggered without waiting`() {
        expectTrigger()

        val (result, _) = publish(config())

        assertEquals(NotificationResultType.OK, result.type)
        assertNotNull(result.output) {
            assertEquals("{p-1}", it.uuid)
            assertEquals(42, it.buildNumber)
            assertEquals("https://bitbucket.org/ws/repo/pipelines/results/42", it.url)
            assertEquals(null, it.state)
            assertEquals("ws", it.workspace)
            assertEquals("repo", it.repository)
            assertEquals("main", it.branch)
            assertEquals("yontrack-echo", it.pipeline)
        }
        verify(exactly = 0) { service.getStatus(any(), any(), any(), any()) }
    }

    @Test
    fun `Blank pipeline name triggers the default pipeline`() {
        expectTrigger(pipeline = null)

        val (result, _) = publish(config(pipeline = ""))

        assertEquals(NotificationResultType.OK, result.type)
        assertEquals(null, result.output?.pipeline)
    }

    @Test
    fun `Pipeline which cannot be triggered is an error`() {
        every { service.trigger(any(), any(), any(), any(), any(), any()) } throws RuntimeException("403 Forbidden")

        val (result, _) = publish(config())

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("Bitbucket pipeline could not be triggered: 403 Forbidden", result.message)
        assertEquals(null, result.output?.uuid)
    }

    @Test
    fun `Sync pipeline triggered once, then waited for in the background`() {
        expectTrigger()

        val (result, progress) = publish(config(callMode = BitbucketPipelinesNotificationChannelConfigCallMode.SYNC))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertNotNull(result.output) {
            assertEquals("{p-1}", it.uuid)
            assertEquals(42, it.buildNumber)
            assertEquals(null, it.state)
            assertEquals(
                NotificationPollingState(
                    intervalSeconds = 10,
                    timeoutSeconds = 60,
                    deadline = now.plusSeconds(60),
                    nextPollAt = now,
                ),
                it.polling
            )
        }
        assertEquals(3, progress.size)
        // The first background state goes through the progress callback
        assertEquals(result.output, progress.last())
        assertNotNull(progress.last().polling)
        verify(exactly = 1) { service.trigger(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { service.getStatus(any(), any(), any(), any()) }
    }

    @ParameterizedTest
    @ValueSource(strings = ["PENDING", "IN_PROGRESS"])
    fun `Polling a pipeline still running keeps waiting`(state: String) {
        expectStatus(status(state, false))

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals(state, result.output?.state)
        assertEquals("{p-1}", result.output?.uuid)
    }

    @Test
    fun `Polling a successful pipeline`() {
        expectStatus(status("SUCCESSFUL", true))

        val result = channel.poll(record())

        assertEquals(NotificationResultType.OK, result.type)
        assertEquals("SUCCESSFUL", result.output?.state)
        assertEquals(trigger.url, result.output?.url)
    }

    @ParameterizedTest
    @ValueSource(strings = ["FAILED", "ERROR", "STOPPED", "EXPIRED"])
    fun `Polling a pipeline completed without success is an error`(state: String) {
        expectStatus(status(state, true))

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals(
            "Bitbucket pipeline https://bitbucket.org/ws/repo/pipelines/results/42 completed with state $state.",
            result.message
        )
        assertEquals(state, result.output?.state)
    }

    @Test
    fun `Polling a pipeline on a server error keeps waiting`() {
        every { service.getStatus(configuration, "ws", "repo", "{p-1}") } throws HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE)

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals("{p-1}", result.output?.uuid)
        assertNotNull(result.output?.polling)
    }

    @Test
    fun `Polling a pipeline on a rate limit keeps waiting`() {
        every { service.getStatus(configuration, "ws", "repo", "{p-1}") } throws HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS)

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ASYNC, result.type)
    }

    @Test
    fun `Polling a pipeline on a transport error keeps waiting`() {
        every { service.getStatus(configuration, "ws", "repo", "{p-1}") } throws ResourceAccessException("Connection refused")

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ASYNC, result.type)
    }

    @Test
    fun `Polling a pipeline on a client error is an error`() {
        every { service.getStatus(configuration, "ws", "repo", "{p-1}") } throws HttpClientErrorException(HttpStatus.NOT_FOUND)

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ERROR, result.type)
    }

    @Test
    fun `Polling a pipeline which cannot be followed is an error`() {
        every { service.getStatus(configuration, "ws", "repo", "{p-1}") } throws RuntimeException("404 Not Found")

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals(
            "Bitbucket pipeline https://bitbucket.org/ws/repo/pipelines/results/42 could not be followed: 404 Not Found",
            result.message
        )
    }

    @Test
    fun `Polling uses the rendered workspace of the output, not the template of the configuration`() {
        expectStatus(status("SUCCESSFUL", true), workspace = "ws-$PROMOTION")

        val result = channel.poll(
            record(
                output = BitbucketPipelinesNotificationChannelOutput(
                    workspace = "ws-$PROMOTION",
                    repository = "repo",
                    branch = "main",
                    pipeline = null,
                    uuid = trigger.uuid,
                    buildNumber = trigger.buildNumber,
                    url = trigger.url,
                ),
                config = config(
                    callMode = BitbucketPipelinesNotificationChannelConfigCallMode.SYNC,
                    workspace = "ws-\${promotionLevel}",
                ),
            )
        )

        assertEquals(NotificationResultType.OK, result.type)
    }

    @Test
    fun `Polling with a configuration which is gone is an error`() {
        val result = channel.poll(record(config = config().copy(config = "unknown")))

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("Bitbucket Cloud configuration cannot be found: unknown", result.message)
    }

    @Test
    fun `Workspace, branch, pipeline and variable values are templated`() {
        expectTrigger(
            workspace = "ws-$PROMOTION",
            branch = "release-$PROMOTION",
            pipeline = "deploy-$PROMOTION",
            variables = mapOf("PROMOTION" to PROMOTION),
        )

        val (result, _) = publish(
            config(
                workspace = "ws-\${promotionLevel}",
                branch = "release-\${promotionLevel}",
                pipeline = "deploy-\${promotionLevel}",
                variables = mapOf("PROMOTION" to "\${promotionLevel}"),
            )
        )

        assertEquals(NotificationResultType.OK, result.type)
        assertNotNull(result.output) {
            assertEquals("ws-$PROMOTION", it.workspace)
            assertEquals("release-$PROMOTION", it.branch)
            assertEquals("deploy-$PROMOTION", it.pipeline)
            assertEquals(listOf(BitbucketPipelinesNotificationChannelConfigVariable("PROMOTION", PROMOTION)), it.variables)
        }
    }

    @Test
    fun `Missing configuration is an invalid configuration`() {
        val result = channel.publish(
            recordId = "1",
            config = config().copy(config = "unknown"),
            event = promotionRunEvent(),
            context = emptyMap(),
            template = null,
        ) { it }

        assertEquals(NotificationResultType.INVALID_CONFIGURATION, result.type)
    }

    private fun promotionRunEvent(): Event {
        val project = Project.of(NameDescription.nd("project", "")).withId(ID.of(1))
        val branch = Branch.of(project, NameDescription.nd("main", "")).withId(ID.of(10))
        val promotionLevel = PromotionLevel.of(branch, NameDescription.nd(PROMOTION, "")).withId(ID.of(100))
        val build = Build.of(branch, NameDescription.nd("1", ""), Signature.of("test")).withId(ID.of(1000))
        val promotionRun = PromotionRun.of(build, promotionLevel, Signature.of("test"), null).withId(ID.of(10000))
        return EventFactoryImpl().newPromotionRun(promotionRun)
    }

    companion object {
        const val PROMOTION = "GOLD"
    }
}
