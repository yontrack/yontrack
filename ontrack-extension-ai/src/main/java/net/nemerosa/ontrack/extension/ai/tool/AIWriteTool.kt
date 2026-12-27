package net.nemerosa.ontrack.extension.ai.tool

import tools.jackson.databind.JsonNode

/**
 * A tool which writes (ADR 0026): a kind distinct from [AITool], which stays read-only by
 * contract.
 *
 * A write tool runs as the calling account, **without** the read-only narrowing: its permissions -
 * and, for an agent, the agent policy - apply as for the GraphQL mutations. It is never run directly
 * by an adapter (the MCP server, later a chat), only through the
 * [agent-action service][net.nemerosa.ontrack.extension.ai.agent.AgentActionService], which resolves
 * the write mode of the caller, records the action, runs it, and records its outcome.
 *
 * Its input is validated against [inputSchema] before [summarize], [project] or [execute] are
 * called.
 */
interface AIWriteTool {

    /**
     * Unique name of the tool, among the read tools as well: 1 to 64 letters, digits, `_` or `-`.
     */
    val name: String

    /**
     * What the tool does and when to call it, for the model.
     */
    val description: String

    /**
     * JSON schema (draft 2020-12) of the input of the tool: a JSON object.
     */
    val inputSchema: JsonNode

    /**
     * Whether the tool may destroy or overwrite something (the `destructiveHint` of MCP).
     */
    val destructive: Boolean

    /**
     * The action the tool would take, for a human: "Promote build 1.4.2 of my-app to GOLD".
     *
     * @param input Valid input
     */
    fun summarize(input: JsonNode): String

    /**
     * Name of the project the action is about, if any: the action and its events are attached to it.
     *
     * @param input Valid input
     */
    fun project(input: JsonNode): String?

    /**
     * Runs the tool.
     *
     * @param input Valid input
     * @return Result, as JSON
     * @throws AIToolException To tell the caller why the call failed - as for [AITool.execute]
     */
    fun execute(input: JsonNode): JsonNode
}
