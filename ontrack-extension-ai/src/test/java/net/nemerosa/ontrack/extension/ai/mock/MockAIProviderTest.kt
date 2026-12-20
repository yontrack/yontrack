package net.nemerosa.ontrack.extension.ai.mock

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIAssistantMessage
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIToolCall
import net.nemerosa.ontrack.extension.ai.provider.AIToolResult
import net.nemerosa.ontrack.extension.ai.provider.AIToolResultMessage
import net.nemerosa.ontrack.extension.ai.provider.AIUserMessage
import net.nemerosa.ontrack.json.parseAsJson
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MockAIProviderTest {

    private val script = """
        [
          {
            "toolCalls": [
              {"id": "call-1", "name": "graphql", "arguments": {"query": "{ projects { name } }"}}
            ],
            "usage": {"inputTokens": 12, "outputTokens": 7}
          },
          {
            "text": "There is one project.",
            "usage": {"inputTokens": 30, "outputTokens": 9}
          }
        ]
    """.trimIndent()

    private val factory = MockAIProviderFactory()

    private fun config(script: String = "", scriptFile: String = "") = AIConfigProperties().apply {
        enabled = true
        provider = "mock"
        models = listOf("mock-model")
        mock.script = script
        mock.scriptFile = scriptFile
    }

    private val firstStep = AIConversation(
        systemPrompt = "You help.",
        messages = listOf(AIUserMessage("How many projects?")),
    )

    private val secondStep = firstStep.copy(
        messages = firstStep.messages + listOf(
            AIAssistantMessage(
                text = null,
                toolCalls = listOf(AIToolCall("call-1", "graphql", """{"query": "{ projects { name } }"}""".parseAsJson())),
            ),
            AIToolResultMessage(listOf(AIToolResult("call-1", "graphql", """{"projects": [{"name": "P"}]}"""))),
        )
    )

    @Test
    fun `The mock kind`() {
        assertEquals("mock", factory.kind)
    }

    @Test
    fun `Replays a scripted exchange, tool call then final answer, with the token counts`() {
        val provider = factory.create(config(script = script))

        val first = provider.call("mock-model", firstStep)
        assertNull(first.text)
        assertEquals(
            listOf(AIToolCall("call-1", "graphql", """{"query": "{ projects { name } }"}""".parseAsJson())),
            first.toolCalls
        )
        assertEquals(12, first.usage.inputTokens)
        assertEquals(7, first.usage.outputTokens)
        assertEquals(19, first.usage.totalTokens)

        val second = provider.call("mock-model", secondStep)
        assertEquals("There is one project.", second.text)
        assertEquals(emptyList(), second.toolCalls)
        assertEquals(39, second.usage.totalTokens)
    }

    @Test
    fun `The reply depends on the conversation only, so that any replica replays the same one`() {
        val provider = factory.create(config(script = script))
        // Same conversation twice: same reply
        assertEquals(provider.call("mock-model", secondStep), provider.call("mock-model", secondStep))
        // Another provider, built from the same script, gives the same reply
        assertEquals(
            provider.call("mock-model", firstStep),
            factory.create(config(script = script)).call("mock-model", firstStep)
        )
    }

    @Test
    fun `A conversation longer than the script is an error`() {
        val provider = factory.create(config(script = """[{"text": "Only one"}]"""))
        val ex = assertThrows<MockAIScriptExhaustedException> {
            provider.call("mock-model", secondStep)
        }
        assertEquals(
            "The mock AI script has 1 reply, and the conversation asks for reply #2.",
            ex.message
        )
    }

    @Test
    fun `Script loaded from a file`(@TempDir dir: Path) {
        val file = dir.resolve("script.json")
        Files.writeString(file, script)
        val provider = factory.create(config(scriptFile = file.toString()))
        assertEquals("There is one project.", provider.call("mock-model", secondStep).text)
    }

    @Test
    fun `A script is required`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.mock.script or ontrack.config.extension.ai.mock.script-file must be set for the mock provider"),
            factory.validate(config())
        )
    }

    @Test
    fun `Only one source of script`(@TempDir dir: Path) {
        val file = dir.resolve("script.json")
        Files.writeString(file, script)
        assertEquals(
            listOf("Only one of ontrack.config.extension.ai.mock.script and ontrack.config.extension.ai.mock.script-file can be set"),
            factory.validate(config(script = script, scriptFile = file.toString()))
        )
    }

    @Test
    fun `A missing script file`(@TempDir dir: Path) {
        val file = dir.resolve("missing.json")
        assertEquals(
            listOf("ontrack.config.extension.ai.mock.script-file: no file at $file"),
            factory.validate(config(scriptFile = file.toString()))
        )
    }

    @Test
    fun `An invalid script`() {
        val problems = factory.validate(config(script = """[{"txt": "typo"}]"""))
        assertEquals(1, problems.size)
        assertTrue(
            problems.single().startsWith("ontrack.config.extension.ai.mock.script is not a valid script: "),
            problems.single()
        )
    }

    @Test
    fun `A script which is not an array`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.mock.script is not a valid script: a JSON array of replies is expected"),
            factory.validate(config(script = """{"text": "Hello"}"""))
        )
    }
}
