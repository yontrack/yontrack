package net.nemerosa.ontrack.extension.ai.mock

import net.nemerosa.ontrack.extension.ai.AIConfigProperties
import net.nemerosa.ontrack.extension.ai.provider.AIProvider
import net.nemerosa.ontrack.extension.ai.provider.AIProviderFactory
import net.nemerosa.ontrack.extension.ai.provider.AIReply
import net.nemerosa.ontrack.extension.ai.provider.ConditionalOnAIEnabled
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.json.parseAsJson
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path

/**
 * The `mock` provider kind: replays scripted replies, and never calls a model.
 *
 * Selected only through the configuration (`ontrack.config.extension.ai.provider=mock`), like the
 * other in-backend mocks. It is what the tests of the assistant use, and nothing else: an instance
 * configured with it answers every user with the same script.
 *
 * The script is a JSON array of [AIReply], given inline (`mock.script`) or in a file
 * (`mock.script-file`), and read once, at startup.
 */
@Component
@ConditionalOnAIEnabled
class MockAIProviderFactory : AIProviderFactory {

    override val kind: String = KIND

    override fun validate(config: AIConfigProperties): List<String> {
        val script = config.mock.script
        val scriptFile = config.mock.scriptFile
        return when {
            script.isBlank() && scriptFile.isBlank() ->
                listOf("$SCRIPT or $SCRIPT_FILE must be set for the mock provider")

            script.isNotBlank() && scriptFile.isNotBlank() ->
                listOf("Only one of $SCRIPT and $SCRIPT_FILE can be set")

            scriptFile.isNotBlank() && !Files.isRegularFile(Path.of(scriptFile)) ->
                listOf("$SCRIPT_FILE: no file at $scriptFile")

            else -> try {
                readReplies(config)
                emptyList()
            } catch (ex: Exception) {
                val property = if (script.isNotBlank()) SCRIPT else SCRIPT_FILE
                listOf("$property is not a valid script: ${ex.message}")
            }
        }
    }

    override fun create(config: AIConfigProperties): AIProvider =
        MockAIProvider(readReplies(config))

    private fun readReplies(config: AIConfigProperties): List<AIReply> {
        val text = config.mock.script.ifBlank {
            Files.readString(Path.of(config.mock.scriptFile))
        }
        val json = text.parseAsJson()
        if (!json.isArray) {
            throw IllegalArgumentException("a JSON array of replies is expected")
        }
        return json.values().map { it.parse<AIReply>() }
    }

    companion object {
        /** Kind of the mock provider */
        const val KIND = "mock"

        private const val SCRIPT = "${AIConfigProperties.PREFIX}.mock.script"
        private const val SCRIPT_FILE = "${AIConfigProperties.PREFIX}.mock.script-file"
    }
}
