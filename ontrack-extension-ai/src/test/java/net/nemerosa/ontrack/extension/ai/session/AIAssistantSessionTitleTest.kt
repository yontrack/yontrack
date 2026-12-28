package net.nemerosa.ontrack.extension.ai.session

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AIAssistantSessionTitleTest {

    @Test
    fun `No message, no title`() {
        assertNull(AIAssistantSessionTitle.of(null))
        assertNull(AIAssistantSessionTitle.of("  \n "))
    }

    @Test
    fun `A short message is the title, its blanks collapsed`() {
        assertEquals("Is this build ready?", AIAssistantSessionTitle.of("  Is this\n  build   ready? "))
    }

    @Test
    fun `A long message is cut, saying so`() {
        val title = AIAssistantSessionTitle.of("a".repeat(200))
        assertEquals("a".repeat(AIAssistantSessionTitle.MAX_LENGTH) + "…", title)
    }

    @Test
    fun `A message of the maximum length is not cut`() {
        val text = "b".repeat(AIAssistantSessionTitle.MAX_LENGTH)
        assertEquals(text, AIAssistantSessionTitle.of(text))
    }

    @Test
    fun `Never half of a surrogate pair`() {
        val text = "c".repeat(AIAssistantSessionTitle.MAX_LENGTH - 1) + "🚀" + "d"
        assertEquals("c".repeat(AIAssistantSessionTitle.MAX_LENGTH - 1) + "…", AIAssistantSessionTitle.of(text))
    }
}
