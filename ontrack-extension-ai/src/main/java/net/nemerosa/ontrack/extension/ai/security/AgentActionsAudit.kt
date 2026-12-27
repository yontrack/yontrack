package net.nemerosa.ontrack.extension.ai.security

import net.nemerosa.ontrack.model.security.GlobalFunction

/**
 * Reading the agent actions of everyone - the writes the agents asked for through the MCP server,
 * whoever their owner (#2305) - read-only: it decides nothing, an action being approved by its owner
 * only.
 *
 * Granted to the administrators only. Never to an agent; allowed to a read-only token whose account
 * holds it, the audit being read-only.
 */
interface AgentActionsAudit : GlobalFunction
