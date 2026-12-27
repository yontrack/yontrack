package net.nemerosa.ontrack.extension.ai.agent

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentWriteModeTest {

    @Test
    fun `The modes are ordered`() {
        assertTrue(AgentWriteMode.READ_ONLY < AgentWriteMode.CONFIRM)
        assertTrue(AgentWriteMode.CONFIRM < AgentWriteMode.AUTO)
    }

    @Test
    fun `The effective mode is the lowest of the ceiling and of the account mode`() {
        AgentWriteMode.entries.forEach { ceiling ->
            AgentWriteMode.entries.forEach { account ->
                assertEquals(
                    minOf(ceiling, account),
                    AgentWriteMode.effective(ceiling = ceiling, account = account, readOnly = false),
                    "ceiling = $ceiling, account = $account",
                )
            }
        }
    }

    @Test
    fun `A read-only caller is always read-only, whatever the ceiling and the account mode`() {
        AgentWriteMode.entries.forEach { ceiling ->
            AgentWriteMode.entries.forEach { account ->
                assertEquals(
                    AgentWriteMode.READ_ONLY,
                    AgentWriteMode.effective(ceiling = ceiling, account = account, readOnly = true),
                )
            }
        }
    }

    @Test
    fun `No account mode is read-only`() {
        assertEquals(
            AgentWriteMode.READ_ONLY,
            AgentWriteMode.effective(ceiling = AgentWriteMode.AUTO, account = null, readOnly = false),
        )
    }

    @Test
    fun `Only auto lets the writes run, until the confirm mode exists`() {
        assertFalse(AgentWriteMode.READ_ONLY.writes)
        assertFalse(AgentWriteMode.CONFIRM.writes)
        assertTrue(AgentWriteMode.AUTO.writes)
    }

    @Test
    fun `Labels of the modes`() {
        assertEquals("read-only", AgentWriteMode.READ_ONLY.label)
        assertEquals("confirm", AgentWriteMode.CONFIRM.label)
        assertEquals("auto", AgentWriteMode.AUTO.label)
    }
}
