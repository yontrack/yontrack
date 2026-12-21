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
}
