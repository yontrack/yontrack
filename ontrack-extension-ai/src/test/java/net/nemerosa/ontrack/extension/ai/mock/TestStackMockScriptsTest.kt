package net.nemerosa.ontrack.extension.ai.mock

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The scripts of the KDSL and UI test stack (`compose/ai/mock-scripts.json`, #2255) are read at
 * startup: an invalid one would fail the stack, far from its cause. Checked here instead.
 */
class TestStackMockScriptsTest {

    private val file: Path = Path.of("..", "compose", "ai", "mock-scripts.json").toAbsolutePath().normalize()

    @Test
    fun `The scripts of the test stack are valid named scripts`() {
        assertTrue(Files.isRegularFile(file), "No scripts at $file")
        val config = AIConfigProperties().apply {
            enabled = true
            provider = MockAIProviderFactory.KIND
            models = listOf("mock-small", "mock-large")
            defaultModel = "mock-small"
            mock.scriptFile = file.toString()
        }
        assertEquals(emptyList(), MockAIProviderFactory().validate(config))
    }

    @Test
    fun `The script of the demo conversation of the development stack is a valid default script`() {
        // `scripts/dev-stack.sh` points the mock provider at it (#2309)
        val demo = Path.of("..", "compose", "ai", "demo-chat-script.json").toAbsolutePath().normalize()
        assertTrue(Files.isRegularFile(demo), "No script at $demo")
        val config = AIConfigProperties().apply {
            enabled = true
            provider = MockAIProviderFactory.KIND
            models = listOf("mock-demo")
            mock.scriptFile = demo.toString()
        }
        assertEquals(emptyList(), MockAIProviderFactory().validate(config))
        assertTrue(MockAIProvider.DEFAULT_SCRIPT in Files.readString(demo), "A default script, for a conversation without a marker")
    }
}
