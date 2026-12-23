package net.nemerosa.ontrack.extension.notifications.polling

import net.nemerosa.ontrack.extension.notifications.channels.AbstractNotificationChannel
import net.nemerosa.ontrack.extension.notifications.channels.NotificationResult
import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecord
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.json.patchInt
import net.nemerosa.ontrack.json.patchString
import net.nemerosa.ontrack.model.events.Event
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import java.util.concurrent.ConcurrentHashMap

data class MockPollingNotificationChannelConfig(
    val target: String,
    val intervalSeconds: Int = 10,
    val timeoutSeconds: Int = 60,
)

data class MockPollingNotificationChannelOutput(
    val target: String,
    val polls: Int = 0,
    val polling: NotificationPollingState? = null,
)

/**
 * Outcome of one poll of the [MockPollingNotificationChannel].
 */
sealed interface MockPollingOutcome {
    data object Pending : MockPollingOutcome
    data object Ok : MockPollingOutcome
    data class Error(val message: String) : MockPollingOutcome
    data class Failure(val message: String) : MockPollingOutcome
}

/**
 * Test-only channel finishing in the background (#2157), whose polls are scripted per target.
 *
 * It lives in the test sources of this module, so that it is registered in its integration tests only.
 */
@Component
class MockPollingNotificationChannel(
    private val clock: NotificationPollingClock,
) : AbstractNotificationChannel<MockPollingNotificationChannelConfig, MockPollingNotificationChannelOutput>(
    MockPollingNotificationChannelConfig::class
), PollingNotificationChannel<MockPollingNotificationChannelConfig, MockPollingNotificationChannelOutput> {

    /**
     * Scripts of the polls, indexed by target: from the number of the poll (starting at 1) to its outcome.
     */
    private val scripts = ConcurrentHashMap<String, (poll: Int) -> MockPollingOutcome>()

    fun script(target: String, script: (poll: Int) -> MockPollingOutcome) {
        scripts[target] = script
    }

    override fun validateParsedConfig(config: MockPollingNotificationChannelConfig) {
    }

    override fun mergeConfig(a: MockPollingNotificationChannelConfig, changes: JsonNode) =
        MockPollingNotificationChannelConfig(
            target = patchString(changes, a::target),
            intervalSeconds = patchInt(changes, a::intervalSeconds),
            timeoutSeconds = patchInt(changes, a::timeoutSeconds),
        )

    override fun publish(
        recordId: String,
        config: MockPollingNotificationChannelConfig,
        event: Event,
        context: Map<String, Any>,
        template: String?,
        outputProgressCallback: (current: MockPollingNotificationChannelOutput) -> MockPollingNotificationChannelOutput
    ): NotificationResult<MockPollingNotificationChannelOutput> = NotificationResult.async(
        MockPollingNotificationChannelOutput(
            target = config.target,
            polling = NotificationPollingState.start(
                now = clock.now(),
                intervalSeconds = config.intervalSeconds,
                timeoutSeconds = config.timeoutSeconds,
            ),
        )
    )

    override fun poll(record: NotificationRecord): NotificationResult<MockPollingNotificationChannelOutput> {
        val config = record.channelConfig.parse<MockPollingNotificationChannelConfig>()
        val previous = record.result.output?.parse<MockPollingNotificationChannelOutput>()
            ?: error("No output for record ${record.id}")
        val output = previous.copy(polls = previous.polls + 1)
        val script = scripts[config.target] ?: error("No script for target ${config.target}")
        return when (val outcome = script(output.polls)) {
            MockPollingOutcome.Pending -> NotificationResult.async(output)
            MockPollingOutcome.Ok -> NotificationResult.ok(output)
            is MockPollingOutcome.Error -> NotificationResult.error(outcome.message, output)
            is MockPollingOutcome.Failure -> throw IllegalStateException(outcome.message)
        }
    }

    override fun toSearchCriteria(text: String): JsonNode =
        mapOf(MockPollingNotificationChannelConfig::target.name to text).asJson()

    override val type: String = TYPE

    override val displayName: String = "Mock polling"

    override val enabled: Boolean = true

    companion object {
        const val TYPE = "mock-polling"
    }
}

/**
 * Fake time for the polling, whose sleeps advance it at once.
 */
class FakeNotificationPollingTime(
    @Volatile var current: java.time.LocalDateTime,
) : NotificationPollingTime {

    val sleeps = mutableListOf<java.time.Duration>()

    override fun now(): java.time.LocalDateTime = current

    override fun sleep(duration: java.time.Duration) {
        sleeps += duration
        current = current.plus(duration)
    }
}
