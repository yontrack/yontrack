package net.nemerosa.ontrack.extension.ai.tool

import net.nemerosa.ontrack.json.asJson
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AIToolResultTruncationTest {

    @Test
    fun `A result which fits is returned as it is`() {
        val result = mapOf("data" to mapOf("projects" to listOf(mapOf("name" to "P")))).asJson()
        assertSame(result, AIToolResultTruncation.truncate(result, 1000))
    }

    @Test
    fun `A result too large has its lists cut, and says so`() {
        val result = mapOf(
            "data" to mapOf(
                "projects" to (1..500).map { mapOf("name" to "project-$it") },
            ),
        ).asJson()
        val truncated = AIToolResultTruncation.truncate(result, 2000)
        assertTrue(truncated.toString().length <= 2000, "Fits")
        assertTrue(truncated.path("truncated").asBoolean(), "Flagged")
        assertTrue(truncated.path("truncation").asString().contains("every list was cut"))
        val projects = truncated.path("data").path("projects")
        assertTrue(projects.size() in 1 until 500, "Some projects are kept")
        assertEquals("project-1", projects.first().path("name").asString(), "The first ones")
    }

    @Test
    fun `A result too large with no list is given as the beginning of its text`() {
        val result = mapOf("data" to mapOf("text" to "x\"".repeat(5000))).asJson()
        val truncated = AIToolResultTruncation.truncate(result, 2000)
        assertTrue(truncated.toString().length <= 2000, "Fits")
        assertTrue(truncated.path("truncated").asBoolean(), "Flagged")
        assertFalse(truncated.has("data"))
        assertTrue(truncated.path("partialResult").asString().startsWith("""{"data":{"text":"x\"x\""""))
    }
}
