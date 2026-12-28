package net.nemerosa.ontrack.demo.seed

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The authorized client of the MCP server of the demo (#2314): the account the seed runs as has one,
 * [DemoContent.MCP_CLIENT], used once, which its profile lists with a last use and a revoke button.
 *
 * The flow itself - registration, approval, token, `/mcp` - is the real server's, checked by seeding
 * the dev stack and by the KDSL acceptance test `ACCDSLMCPOAuth`.
 */
class DemoMcpClientSeedTest {

    private val clock = Clock.fixed(Instant.parse("2026-12-28T10:15:30Z"), ZoneOffset.UTC)

    @Test
    fun `the seeding account has one authorized MCP client, used`() {
        val target = InMemoryDemoTarget()
        DemoSeed(target, clock, log = {}).run(DemoContent.dataset(emptyList()))

        val client = target.mcpClients.single()
        assertEquals(DemoContent.MCP_CLIENT, client.spec.name)
        assertTrue(client.used, "The client called the MCP server once")
    }

    @Test
    fun `a second reset revokes it and authorizes it again, leaving one`() {
        val target = InMemoryDemoTarget()
        DemoSeed(target, clock, log = {}).run(DemoContent.dataset(emptyList()))
        DemoSeed(target, clock, log = {}).run(DemoContent.dataset(emptyList()))

        assertEquals(listOf(DemoContent.MCP_CLIENT), target.mcpClients.map { it.spec.name })
        assertTrue("revoke MCP client ${DemoContent.MCP_CLIENT}" in target.journal)
    }

    @Test
    fun `a client authorized by somebody else with the seeding account is left`() {
        val target = InMemoryDemoTarget()
        target.mcpClients += InMemoryDemoTarget.InMemoryMcpClient(
            McpClientSpec(name = "Claude", redirectUri = "https://claude.ai/api/mcp/auth_callback"),
            used = true,
        )
        DemoSeed(target, clock, log = {}).run(DemoContent.dataset(emptyList()))

        assertEquals(setOf("Claude", DemoContent.MCP_CLIENT), target.mcpClients.map { it.spec.name }.toSet())
    }

    @Test
    fun `without the authorization server, the client is left out and the rest is seeded`() {
        val target = InMemoryDemoTarget(
            unavailableCapabilities = mapOf(DemoCapability.MCP_OAUTH to "/oauth/register is not routed to the backend"),
        )
        val log = mutableListOf<String>()
        DemoSeed(target, clock, log = { log += it }).run(DemoContent.dataset(emptyList()))

        assertTrue(target.mcpClients.isEmpty())
        assertTrue(
            log.any {
                it == "Leaving out the authorized MCP clients: the authorization server of the MCP server is not " +
                        "available on this instance - /oauth/register is not routed to the backend"
            },
            log.joinToString("\n"),
        )
        assertTrue(target.projects().any { it.name == DemoContent.VETS })
    }

    @Test
    fun `an authorized MCP client redirects to https or to a loopback address`() {
        val dataset = DemoContent.dataset(emptyList()).copy(
            mcpClients = listOf(McpClientSpec(name = "Bad", redirectUri = "http://example.com/callback")),
        )
        val ex = kotlin.runCatching { dataset.validate() }.exceptionOrNull()
        assertTrue(
            ex?.message?.contains("neither an https URL nor a loopback http one") == true,
            ex?.message ?: "No problem found",
        )
    }
}
