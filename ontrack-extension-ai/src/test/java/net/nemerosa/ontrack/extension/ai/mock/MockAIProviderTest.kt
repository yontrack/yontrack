package net.nemerosa.ontrack.extension.ai.mock

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIAssistantMessage
import net.nemerosa.ontrack.extension.ai.provider.AIConversation
import net.nemerosa.ontrack.extension.ai.provider.AIMessage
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
    fun `A script which is neither an array nor an object`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.mock.script is not a valid script: a JSON array of replies, or an object of named scripts, is expected"),
            factory.validate(config(script = "\"Hello\""))
        )
    }

    @Test
    fun `A named script which is not an array`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.mock.script is not a valid script: the script `text` is not a JSON array of replies"),
            factory.validate(config(script = """{"text": "Hello"}"""))
        )
    }

    @Test
    fun `An invalid name of script`() {
        assertEquals(
            listOf("ontrack.config.extension.ai.mock.script is not a valid script: the name `two words` is not made of letters, digits, `-` and `_` only"),
            factory.validate(config(script = """{"two words": []}"""))
        )
    }

    private val namedScripts = """
        {
          "count": [
            {
              "toolCalls": [
                {"id": "call-1", "name": "graphql", "arguments": {"query": "{ projects { name } }"}}
              ]
            },
            {"text": "There is one project."}
          ],
          "greet": [
            {"text": "Hello."},
            {"text": "Hello again."}
          ]
        }
    """.trimIndent()

    private fun conversation(vararg messages: AIMessage) = AIConversation(
        systemPrompt = "You help.",
        messages = messages.toList(),
    )

    @Test
    fun `A named script is selected by the marker of the first message of the conversation`() {
        val provider = factory.create(config(script = namedScripts))

        val greeting = conversation(AIUserMessage("[mock:greet] Hi"))
        assertEquals("Hello.", provider.call("mock-model", greeting).text)
        // Second turn: its message carries no marker, the script is still the one of the first message
        assertEquals(
            "Hello again.",
            provider.call(
                "mock-model",
                conversation(AIUserMessage("[mock:greet] Hi"), AIAssistantMessage("Hello."), AIUserMessage("Hi again")),
            ).text
        )

        // Another conversation, another script, from its first reply
        val count = conversation(AIUserMessage("How many projects? [mock:count]"))
        assertEquals("call-1", provider.call("mock-model", count).toolCalls.single().id)
    }

    @Test
    fun `With named scripts, a conversation without a marker is an error`() {
        val provider = factory.create(config(script = namedScripts))
        val ex = assertThrows<MockAIScriptNotFoundException> {
            provider.call("mock-model", conversation(AIUserMessage("Hi")))
        }
        assertEquals(
            "The first message of the conversation names no mock AI script: start it with [mock:<name>], " +
                    "<name> being one of count, greet.",
            ex.message
        )
    }

    @Test
    fun `With named scripts, a conversation without a marker replays the default script when there is one`() {
        val scripts = """
            {
              "default": [{"text": "Default answer."}, {"text": "Second default answer."}],
              "greet": [{"text": "Hello."}]
            }
        """.trimIndent()
        val provider = factory.create(config(script = scripts))
        assertEquals("Default answer.", provider.call("mock-model", conversation(AIUserMessage("Hi"))).text)
        assertEquals(
            "Second default answer.",
            provider.call(
                "mock-model",
                conversation(AIUserMessage("Hi"), AIAssistantMessage("Default answer."), AIUserMessage("Again")),
            ).text
        )
        // A marker still names its script
        assertEquals("Hello.", provider.call("mock-model", conversation(AIUserMessage("[mock:greet] Hi"))).text)
    }

    @Test
    fun `With named scripts, a marker naming no script is an error`() {
        val provider = factory.create(config(script = namedScripts))
        val ex = assertThrows<MockAIScriptNotFoundException> {
            provider.call("mock-model", conversation(AIUserMessage("[mock:other] Hi")))
        }
        assertEquals(
            "There is no mock AI script named other: the scripts are count, greet.",
            ex.message
        )
    }

    @Test
    fun `A named script exhausted is an error`() {
        val provider = factory.create(config(script = namedScripts))
        val ex = assertThrows<MockAIScriptExhaustedException> {
            provider.call(
                "mock-model",
                conversation(
                    AIUserMessage("[mock:greet] Hi"),
                    AIAssistantMessage("Hello."),
                    AIUserMessage("Hi"),
                    AIAssistantMessage("Hello again."),
                    AIUserMessage("Hi"),
                ),
            )
        }
        assertEquals("The mock AI script has 2 replies, and the conversation asks for reply #3.", ex.message)
    }

    @Test
    fun `The input of the first message replaces the placeholder in the text and in the arguments of the tool calls`() {
        val provider = factory.create(
            config(
                script = """
                    {
                      "lookup": [
                        {
                          "text": "Looking for {{input}}.",
                          "toolCalls": [
                            {
                              "id": "call-1",
                              "name": "graphql",
                              "arguments": {
                                "query": "query(${'$'}name: String!) { projects(name: ${'$'}name) { name } }",
                                "variables": {"name": "{{input}}", "names": ["{{input}}", "other"], "count": 1}
                              }
                            }
                          ]
                        }
                      ]
                    }
                """.trimIndent()
            )
        )
        val reply = provider.call("mock-model", conversation(AIUserMessage("  [mock:lookup]   my-project  ")))
        assertEquals("Looking for my-project.", reply.text)
        assertEquals(
            """{"query": "query(${'$'}name: String!) { projects(name: ${'$'}name) { name } }", "variables": {"name": "my-project", "names": ["my-project", "other"], "count": 1}}""".parseAsJson(),
            reply.toolCalls.single().arguments
        )
    }

    @Test
    fun `The placeholder is replaced with a single script too`() {
        val provider = factory.create(config(script = """[{"text": "You said: {{input}}"}]"""))
        assertEquals("You said: Hi", provider.call("mock-model", conversation(AIUserMessage("Hi"))).text)
    }
}
