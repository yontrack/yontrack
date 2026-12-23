package net.nemerosa.ontrack.extension.gitlab.notifications

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.nemerosa.ontrack.extension.gitlab.model.GitLabConfiguration
import net.nemerosa.ontrack.extension.gitlab.pipelines.GitLabPipelineStatus
import net.nemerosa.ontrack.extension.gitlab.pipelines.GitLabPipelineTrigger
import net.nemerosa.ontrack.extension.gitlab.pipelines.GitLabPipelinesService
import net.nemerosa.ontrack.extension.gitlab.service.GitLabConfigurationService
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

class GitLabPipelineNotificationChannelTest {

    private val configuration = GitLabConfiguration(
        name = "gl",
        url = "https://gitlab.com",
        token = "very-secret-token",
    )

    private val configurationService = mockk<GitLabConfigurationService>().apply {
        every { findConfiguration("gl") } returns configuration
        every { findConfiguration("unknown") } returns null
    }

    private val service = mockk<GitLabPipelinesService>()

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
            override fun now(): LocalDateTime = this@GitLabPipelineNotificationChannelTest.now
            override fun sleep(duration: Duration) {}
        }
    }

    private val channel = GitLabPipelineNotificationChannel(
        gitLabConfigurationService = configurationService,
        eventTemplatingService = eventTemplatingService,
        gitLabPipelinesService = service,
        clock = clock,
    )

    private val url = "https://gitlab.com/group/project/-/pipelines/61"

    private val trigger = GitLabPipelineTrigger(id = 61, iid = 21, url = url, status = "created")

    private fun status(status: String, completed: Boolean) = GitLabPipelineStatus(
        id = 61,
        iid = 21,
        url = url,
        status = status,
        completed = completed,
    )

    private fun config(
        callMode: GitLabPipelineNotificationChannelConfigCallMode = GitLabPipelineNotificationChannelConfigCallMode.ASYNC,
        project: String = "group/project",
        ref: String = "main",
        variables: Map<String, String> = emptyMap(),
    ) = GitLabPipelineNotificationChannelConfig(
        config = "gl",
        project = project,
        ref = ref,
        variables = variables.map { (name, value) -> GitLabPipelineNotificationChannelConfigVariable(name, value) },
        callMode = callMode,
        timeoutSeconds = 60,
    )

    private fun expectTrigger(
        project: String = "group/project",
        ref: String = "main",
        variables: Map<String, String> = emptyMap(),
    ) {
        every { service.trigger(configuration, project, ref, variables) } returns trigger
    }

    private fun expectStatus(status: GitLabPipelineStatus) {
        every { service.getStatus(configuration, "group/project", 61) } returns status
    }

    /**
     * Record of a notification whose pipeline has been triggered, as the poller sees it.
     */
    private fun record(
        output: GitLabPipelineNotificationChannelOutput = GitLabPipelineNotificationChannelOutput(
            project = "group/project",
            ref = "main",
            id = 61,
            iid = 21,
            url = url,
            status = "created",
            polling = NotificationPollingState.start(now, intervalSeconds = 10, timeoutSeconds = 60),
        ),
        config: GitLabPipelineNotificationChannelConfig = config(callMode = GitLabPipelineNotificationChannelConfigCallMode.SYNC),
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

    private fun publish(config: GitLabPipelineNotificationChannelConfig) =
        mutableListOf<GitLabPipelineNotificationChannelOutput>().let { progress ->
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
            assertEquals(61, it.id)
            assertEquals(21, it.iid)
            assertEquals(url, it.url)
            assertEquals("created", it.status)
            assertEquals("group/project", it.project)
            assertEquals("main", it.ref)
        }
        verify(exactly = 0) { service.getStatus(any(), any(), any()) }
    }

    @Test
    fun `Pipeline which cannot be triggered is an error`() {
        every { service.trigger(any(), any(), any(), any()) } throws RuntimeException("403 Forbidden")

        val (result, _) = publish(config())

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("GitLab pipeline could not be triggered: 403 Forbidden", result.message)
        assertEquals(null, result.output?.id)
    }

    @Test
    fun `Sync pipeline triggered once, then waited for in the background`() {
        expectTrigger()

        val (result, progress) = publish(config(callMode = GitLabPipelineNotificationChannelConfigCallMode.SYNC))

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertNotNull(result.output) {
            assertEquals(61, it.id)
            assertEquals("created", it.status)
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
        assertEquals(listOf(null, "created", "created"), progress.map { it.status })
        // The first background state goes through the progress callback
        assertEquals(result.output, progress.last())
        assertNotNull(progress.last().polling)
        verify(exactly = 1) { service.trigger(any(), any(), any(), any()) }
        verify(exactly = 0) { service.getStatus(any(), any(), any()) }
    }

    @Test
    fun `Polling a pipeline still running keeps waiting`() {
        expectStatus(status("running", false))

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals("running", result.output?.status)
        assertEquals(61, result.output?.id)
    }

    @Test
    fun `Polling a successful pipeline`() {
        expectStatus(status("success", true))

        val result = channel.poll(record())

        assertEquals(NotificationResultType.OK, result.type)
        assertEquals("success", result.output?.status)
        assertEquals(url, result.output?.url)
    }

    @ParameterizedTest
    @ValueSource(strings = ["failed", "canceled", "skipped", "manual"])
    fun `Polling a pipeline completed without success is an error`(status: String) {
        expectStatus(status(status, true))

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("GitLab pipeline $url completed with status $status.", result.message)
        assertEquals(status, result.output?.status)
    }

    @Test
    fun `Polling a pipeline on a server error keeps waiting`() {
        every { service.getStatus(configuration, "group/project", 61) } throws HttpServerErrorException(HttpStatus.BAD_GATEWAY)

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ASYNC, result.type)
        assertEquals("created", result.output?.status)
        assertNotNull(result.output?.polling)
    }

    @Test
    fun `Polling a pipeline on a rate limit keeps waiting`() {
        every { service.getStatus(configuration, "group/project", 61) } throws HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS)

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ASYNC, result.type)
    }

    @Test
    fun `Polling a pipeline on a transport error keeps waiting`() {
        every { service.getStatus(configuration, "group/project", 61) } throws ResourceAccessException("Connection refused")

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ASYNC, result.type)
    }

    @Test
    fun `Polling a pipeline on a client error is an error`() {
        every { service.getStatus(configuration, "group/project", 61) } throws HttpClientErrorException(HttpStatus.NOT_FOUND)

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ERROR, result.type)
    }

    @Test
    fun `Polling a pipeline which cannot be followed is an error`() {
        every { service.getStatus(configuration, "group/project", 61) } throws RuntimeException("404 Not Found")

        val result = channel.poll(record())

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("GitLab pipeline $url could not be followed: 404 Not Found", result.message)
        assertEquals("created", result.output?.status)
    }

    @Test
    fun `Polling uses the rendered project of the output, not the template of the configuration`() {
        every { service.getStatus(configuration, "group/project-$PROMOTION", 61) } returns status("success", true)

        val result = channel.poll(
            record(
                output = GitLabPipelineNotificationChannelOutput(
                    project = "group/project-$PROMOTION",
                    ref = "main",
                    id = 61,
                    iid = 21,
                    url = url,
                ),
                config = config(
                    callMode = GitLabPipelineNotificationChannelConfigCallMode.SYNC,
                    project = "group/project-\${promotionLevel}",
                ),
            )
        )

        assertEquals(NotificationResultType.OK, result.type)
    }

    @Test
    fun `Polling with a configuration which is gone is an error`() {
        val result = channel.poll(record(config = config().copy(config = "unknown")))

        assertEquals(NotificationResultType.ERROR, result.type)
        assertEquals("GitLab configuration cannot be found: unknown", result.message)
    }

    @Test
    fun `Project, ref and variable values are templated`() {
        expectTrigger(
            project = "group/project-$PROMOTION",
            ref = "release-$PROMOTION",
            variables = mapOf("PROMOTION" to PROMOTION),
        )

        val (result, _) = publish(
            config(
                project = "group/project-\${promotionLevel}",
                ref = "release-\${promotionLevel}",
                variables = mapOf("PROMOTION" to "\${promotionLevel}"),
            )
        )

        assertEquals(NotificationResultType.OK, result.type)
        assertNotNull(result.output) {
            assertEquals("group/project-$PROMOTION", it.project)
            assertEquals("release-$PROMOTION", it.ref)
            assertEquals(
                listOf(GitLabPipelineNotificationChannelConfigVariable("PROMOTION", PROMOTION)),
                it.variables
            )
        }
    }

    @Test
    fun `The token of the configuration never reaches the output`() {
        expectTrigger(variables = mapOf("VERSION" to "1.0.0"))
        val (result, progress) = publish(config(variables = mapOf("VERSION" to "1.0.0")))

        assertEquals(NotificationResultType.OK, result.type)
        (progress + listOfNotNull(result.output)).forEach { output ->
            assertFalse(
                output.toString().contains("very-secret-token"),
                "The output does not carry the token of the configuration"
            )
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
