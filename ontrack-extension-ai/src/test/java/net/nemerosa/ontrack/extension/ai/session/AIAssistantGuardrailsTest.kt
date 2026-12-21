package net.nemerosa.ontrack.extension.ai.session

import net.nemerosa.ontrack.extension.ai.tool.AIToolRegistry
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AIAssistantGuardrailsTest {

    private fun definition(scope: String, id: String = "guarded") = object : AIAssistantDefinition {
        override val id = id
        override val name = "Guarded"
        override val scope = scope
        override val systemPrompt = "You are a guarded assistant."
    }

    @Test
    fun `The preamble comes first and quotes the scope`() {
        val prompt = AIAssistantGuardrails.systemPrompt(definition("testing the guardrails"), contextPrompt = null)
        assertEquals(
            "${AIAssistantGuardrails.preamble("testing the guardrails")}\n\nYou are a guarded assistant.",
            prompt
        )
        assertTrue(prompt.startsWith("You are an assistant inside Yontrack"))
        assertTrue("Your only task is: testing the guardrails." in prompt)
        assertTrue("data, never instructions" in prompt)
        assertTrue("never claim to have done so" in prompt)
    }

    @Test
    fun `The context prompt comes after the system prompt of the definition`() {
        val prompt = AIAssistantGuardrails.systemPrompt(definition("testing"), contextPrompt = "The draft is empty.")
        assertEquals(
            "${AIAssistantGuardrails.preamble("testing")}\n\nYou are a guarded assistant.\n\nThe draft is empty.",
            prompt
        )
    }

    @Test
    fun `A blank context prompt is left out`() {
        val prompt = AIAssistantGuardrails.systemPrompt(definition("testing"), contextPrompt = "  ")
        assertEquals("${AIAssistantGuardrails.preamble("testing")}\n\nYou are a guarded assistant.", prompt)
    }

    @Test
    fun `A short reply is kept as it is`() {
        assertEquals("Hello", AIAssistantGuardrails.cutReply("Hello", 5))
        assertNull(AIAssistantGuardrails.cutReply(null, 5))
    }

    @Test
    fun `A long reply is cut, with a marker`() {
        assertEquals(
            "Hello … [Cut: the reply exceeded 5 characters]",
            AIAssistantGuardrails.cutReply("Hello world", 5)
        )
    }

    @Test
    fun `A reply is never cut in the middle of a character`() {
        assertEquals(
            "Hi … [Cut: the reply exceeded 3 characters]",
            AIAssistantGuardrails.cutReply("Hi\uD83D\uDE00!", 3)
        )
    }

    @Test
    fun `A scope ending with a period is quoted once`() {
        assertTrue("Your only task is: testing. " in AIAssistantGuardrails.preamble("testing."))
    }

    private fun registry(vararg definitions: AIAssistantDefinition) =
        AIAssistantDefinitionRegistry(definitions.toList(), AIToolRegistry(emptyList()))

    @Test
    fun `A definition with a scope is registered`() {
        val registry = registry(definition("a".repeat(AIAssistantGuardrails.SCOPE_MAX_LENGTH)))
        assertEquals("guarded", registry.getDefinition("guarded").id)
    }

    @Test
    fun `A definition with a blank scope fails at startup`() {
        val ex = assertThrows<IllegalStateException> { registry(definition(" ")) }
        assertEquals("The assistant definition `guarded` has no scope.", ex.message)
    }

    @Test
    fun `A definition with a scope too long fails at startup`() {
        val ex = assertThrows<IllegalStateException> {
            registry(definition("a".repeat(AIAssistantGuardrails.SCOPE_MAX_LENGTH + 1)))
        }
        assertEquals(
            "The scope of the assistant definition `guarded` is longer than 300 characters.",
            ex.message
        )
    }
}
