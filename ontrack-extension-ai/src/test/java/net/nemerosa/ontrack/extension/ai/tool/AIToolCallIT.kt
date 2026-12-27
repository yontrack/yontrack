package net.nemerosa.ontrack.extension.ai.tool

import net.nemerosa.ontrack.extension.ai.session.TestBlockingAITool
import net.nemerosa.ontrack.graphql.AbstractQLKTITSupport
import net.nemerosa.ontrack.it.waitUntil
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * A tool called by its name, outside of any assistant - as the MCP server calls it (#2303) - with
 * the AI assistant disabled (the default): the registry, the validation of the input and the timeout
 * work without it.
 */
@TestPropertySource(
    properties = [
        "ontrack.config.extension.ai.tool-timeout=1",
    ]
)
@OptIn(ExperimentalTime::class)
class AIToolCallIT : AbstractQLKTITSupport() {

    @Autowired
    private lateinit var toolExecutor: AIToolExecutor

    @Autowired
    private lateinit var blockingTool: TestBlockingAITool

    @AfterEach
    fun release() {
        blockingTool.reset()
    }

    @Test
    fun `A tool returns its result`() {
        val outcome = asUser { toolExecutor.call("test_echo", """{"text": "Hi"}""".parseAsJson()) }
        assertIs<AIToolOutcome.Success>(outcome)
        assertEquals("Hi", outcome.result.path("echo").asString())
    }

    @Test
    fun `An unknown tool is a failure`() {
        val outcome = asUser { toolExecutor.call("test_unknown", "{}".parseAsJson()) }
        assertEquals(AIToolOutcome.Failure("No tool named `test_unknown`."), outcome)
    }

    @Test
    fun `An invalid input is a failure`() {
        val outcome = asUser { toolExecutor.call("test_echo", "{}".parseAsJson()) }
        assertIs<AIToolOutcome.Failure>(outcome)
        assertEquals(true, outcome.message.startsWith("Invalid input for the tool `test_echo`: "), outcome.message)
    }

    @Test
    fun `The message of a tool error is the failure`() {
        val outcome = asUser { toolExecutor.call("test_failing", "{}".parseAsJson()) }
        assertEquals(AIToolOutcome.Failure("This tool always fails."), outcome)
    }

    @Test
    fun `A tool which does not answer in time is a failure`() {
        val outcome = asUser { toolExecutor.call("test_blocking", "{}".parseAsJson()) }
        assertEquals(
            AIToolOutcome.Failure(
                "The tool `test_blocking` did not answer within 1 second. " +
                        "Call it with a narrower input, or answer without it."
            ),
            outcome,
        )
        waitUntil("Tool interrupted", interval = 100.milliseconds, timeout = 10.seconds) {
            blockingTool.interrupted
        }
    }
}
