package net.nemerosa.ontrack.extension.mcp.security

import net.nemerosa.ontrack.model.security.GlobalFunction

/**
 * Using the MCP server of Yontrack (ADR 0026): what the caller reads through it is what it may read
 * anyway, the server only being another way in.
 *
 * Held by the administrators, and by the accounts and groups given the `AI_ASSISTANT_USER` role.
 * Allowed to an agent whose owner holds it, and to a read-only token whose account holds it: an
 * agent is the very client of an MCP server, and the server is read-only.
 */
interface McpUse : GlobalFunction
