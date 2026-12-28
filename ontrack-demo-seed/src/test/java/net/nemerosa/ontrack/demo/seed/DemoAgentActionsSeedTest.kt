package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The agent actions of the demo (#2305): [DemoContent.AGENT_CLAUDE] writes through the MCP server with
 * its token, in one of its sessions - a build and its validation at once in `auto`, then a promotion
 * left pending in `confirm` - and the ceiling is left at `confirm`.
 *
 * The in-memory target applies the write modes as the server does - a mode never above the ceiling,
 * the effective one the lowest of the two - so that a seed setting them in the wrong order fails
 * here. The real server is checked by seeding the dev stack.
 */
class DemoAgentActionsSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-12-27T10:15:30Z"), ZoneOffset.UTC)

    private val claude = "${DemoContent.AGENT_CLAUDE}[agent]"

    @Test
    fun `an agent writes through the MCP server, some writes executed and a promotion left pending`() {
        val target = InMemoryDemoTarget()
        DemoSeed(target, clock, log = {}).run(DemoContent.dataset(emptyList()))

        assertEquals(
            listOf(
                "create_build" to "executed",
                "create_validation_run" to "executed",
                "promote_build" to "pending",
            ),
            target.agentActions.map { it.tool to it.status },
        )
        assertTrue(target.agentActions.all { it.agent == claude })
        assertTrue(target.agentActions.all { it.session == "vets-mcp-${DemoContent.VETS_MCP_BUILD}" })
        val promotion = target.agentActions.last().arguments
        assertEquals(DemoContent.VETS, promotion["project"])
        assertEquals(DemoContent.VETS_MCP_BUILD, promotion["build"])
        assertEquals(DemoContent.BRONZE, promotion["promotion"])
        // Left in confirm
        assertEquals("CONFIRM", target.agentWriteCeiling)
        assertEquals("CONFIRM", target.agents.single { it.identifier == claude }.writeMode)
    }

    @Test
    fun `a second reset gives the same agent actions`() {
        val target = InMemoryDemoTarget()
        DemoSeed(target, clock, log = {}).run(DemoContent.dataset(emptyList()))
        val first = target.agentActions.toList()
        DemoSeed(target, clock, log = {}).run(DemoContent.dataset(emptyList()))
        assertEquals(first, target.agentActions)
    }

    @Test
    fun `without the MCP server, the writes are left out and the rest is seeded`() {
        val target = InMemoryDemoTarget(
            unavailableCapabilities = mapOf(DemoCapability.MCP_SERVER to "it is not enabled"),
        )
        val log = mutableListOf<String>()
        DemoSeed(target, clock, log = { log += it }).run(DemoContent.dataset(emptyList()))

        assertTrue(target.agentActions.isEmpty())
        assertEquals("READ_ONLY", target.agentWriteCeiling)
        assertTrue(
            log.any { it == "Leaving out the writes of the agents: the MCP server is not available on this instance - it is not enabled" },
            log.joinToString("\n"),
        )
        assertTrue(target.projects().any { it.name == DemoContent.VETS })
    }

    @Test
    fun `the writes must be by an agent of the dataset`() {
        val dataset = DemoContent.dataset(emptyList()).let {
            it.copy(agentWrites = it.agentWrites!!.copy(session = AgentSessionSpec(agent = "nobody", id = "s")))
        }
        val ex = kotlin.runCatching { dataset.validate() }.exceptionOrNull()
        assertTrue(ex?.message?.contains("by the agent nobody, which the dataset does not declare") == true, ex?.message)
    }

    @Test
    fun `the AI chat of the seeding account is left in confirm, within its ceiling, whatever the MCP server`() {
        listOf(
            InMemoryDemoTarget(),
            InMemoryDemoTarget(unavailableCapabilities = mapOf(DemoCapability.MCP_SERVER to "it is not enabled")),
        ).forEach { target ->
            DemoSeed(target, clock, log = {}).run(DemoContent.dataset(emptyList()))
            assertEquals("CONFIRM", target.chatWriteCeiling)
            assertEquals("CONFIRM", target.chatWriteMode)
        }
    }
}
