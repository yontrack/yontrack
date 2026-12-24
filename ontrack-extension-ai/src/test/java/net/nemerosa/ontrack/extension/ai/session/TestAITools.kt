package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import net.nemerosa.ontrack.model.security.ReadOnlyStatus
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.StructureService
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Tools of the tests, used by [TestAIToolsAssistantDefinition].
 */
private val OBJECT_SCHEMA = """{"type": "object"}""".parseAsJson()

/**
 * Echoes its `text`, recording who ran it. A call whose text is [gatedText] waits for [gate] to
 * open, for a test to see the steps stored while the turn runs.
 */
@Component
class TestEchoAITool(
    private val securityService: SecurityService,
) : AITool {

    /** Read-only status of the user running each call, by text */
    val runs = ConcurrentHashMap<String, ReadOnlyStatus>()

    @Volatile
    var gate: CountDownLatch? = null

    @Volatile
    var gatedText: String? = null

    override val name = "test_echo"
    override val description = "Echoes a text"
    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {"text": {"type": "string"}},
            "required": ["text"],
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val text = input.path("text").asString()
        securityService.currentUser?.readOnly?.let { runs[text] = it }
        if (text == gatedText) {
            gate?.await(120, TimeUnit.SECONDS)
        }
        return mapOf("echo" to text).asJson()
    }
}

/**
 * Always fails, with a message for the model.
 */
@Component
class TestFailingAITool : AITool {
    override val name = "test_failing"
    override val description = "Always fails"
    override val inputSchema = OBJECT_SCHEMA
    override fun execute(input: JsonNode): JsonNode = throw AIToolException("This tool always fails.")
}

/**
 * Attempts a write: changes the description of the [target] project.
 */
@Component
class TestWritingAITool(
    private val structureService: StructureService,
) : AITool {

    @Volatile
    var target: Int? = null

    override val name = "test_write"
    override val description = "Attempts a write"
    override val inputSchema = OBJECT_SCHEMA

    override fun execute(input: JsonNode): JsonNode {
        val project = structureService.getProject(ID.of(target ?: error("No target")))
        structureService.saveProject(project.withDescription("Written by a tool"))
        return mapOf("written" to true).asJson()
    }
}

/**
 * Returns a result larger than the configured maximum size.
 */
@Component
class TestBigAITool : AITool {
    override val name = "test_big"
    override val description = "Returns a big result"
    override val inputSchema = OBJECT_SCHEMA
    override fun execute(input: JsonNode): JsonNode = mapOf("text" to "x".repeat(1000)).asJson()
}

/**
 * Never returns by itself: waits for [release], recording who ran it and whether it was
 * interrupted.
 */
@Component
class TestBlockingAITool(
    private val securityService: SecurityService,
) : AITool {

    /** Opened once the tool runs */
    @Volatile
    var started = CountDownLatch(1)

    /** Opened to let the tool return */
    @Volatile
    var release = CountDownLatch(1)

    @Volatile
    var interrupted = false

    @Volatile
    var account: Int? = null

    @Volatile
    var readOnly: ReadOnlyStatus? = null

    fun reset() {
        release.countDown()
        started = CountDownLatch(1)
        release = CountDownLatch(1)
        interrupted = false
        account = null
        readOnly = null
    }

    override val name = "test_blocking"
    override val description = "Never returns"
    override val inputSchema = OBJECT_SCHEMA

    override fun execute(input: JsonNode): JsonNode {
        account = securityService.currentUser?.account?.id()
        readOnly = securityService.currentUser?.readOnly
        started.countDown()
        try {
            release.await(120, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            interrupted = true
            Thread.currentThread().interrupt()
        }
        return mapOf("blocked" to false).asJson()
    }
}

/**
 * A registered tool which [TestAIToolsAssistantDefinition] does not list.
 */
@Component
class TestUnlistedAITool : AITool {

    @Volatile
    var called = false

    override val name = "test_unlisted"
    override val description = "Not listed by the assistant"
    override val inputSchema = OBJECT_SCHEMA
    override fun execute(input: JsonNode): JsonNode {
        called = true
        return mapOf("unlisted" to true).asJson()
    }
}

/**
 * Assistant of the tests using tools.
 */
@Component
class TestAIToolsAssistantDefinition : AIAssistantDefinition {

    /** Contexts given to [contextPrompt] */
    val contexts = ConcurrentHashMap.newKeySet<AIAssistantSessionContext>()

    override val id = ID
    override val name = "Test assistant with tools"
    override val scope = "testing the tools of the assistant engine"
    override val systemPrompt = "You are a test assistant with tools."
    override val tools = listOf("test_echo", "test_failing", "test_write", "test_big", "test_blocking")

    override fun contextPrompt(context: AIAssistantSessionContext): String {
        contexts += context
        return "The session is about ${context.type} ${context.id}."
    }

    companion object {
        const val ID = "test-tools"
    }
}
