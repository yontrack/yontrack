import {gql} from "graphql-request";
import {graphQLCall, graphQLCallMutation} from "@ontrack/graphql";
import {registerAgent} from "@ontrack/agents";

/**
 * The agent actions (#2305): an agent of the current user asking, through the MCP server, for a write
 * which waits for the approval of its owner.
 */

/**
 * Calls a tool of the MCP server, as the given token - a stateless server, no initialisation
 *
 * @return The `result` of the JSON-RPC answer
 */
export const callMcpTool = async (connection, token, name, args) => {
    const response = await fetch(`${connection.backend}/mcp`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
            'Accept': 'application/json, text/event-stream',
            'MCP-Protocol-Version': '2025-06-18',
            'X-Ontrack-Token': token,
            'User-Agent': 'ui-tests/1.0',
        },
        body: JSON.stringify({jsonrpc: '2.0', id: 1, method: 'tools/call', params: {name, arguments: args}}),
    })
    const text = (await response.text()).trim()
    if (response.status !== 200) {
        throw new Error(`MCP ${name}: ${response.status} ${text}`)
    }
    const json = text.startsWith('{') ?
        JSON.parse(text) :
        JSON.parse(text.split('\n').find(line => line.startsWith('data:')).substring('data:'.length).trim())
    return json.result
}

/**
 * Sets the write mode of an agent of the current user on the MCP channel
 */
export const setAgentWriteMode = async (ontrack, agentId, mode) =>
    graphQLCallMutation(
        ontrack.connection,
        'setAgentWriteMode',
        gql`
            mutation SetAgentWriteMode($mode: AgentWriteMode!, $agentId: Int) {
                setAgentWriteMode(input: {channel: MCP, mode: $mode, agentId: $agentId}) {
                    errors {
                        message
                    }
                }
            }
        `,
        {mode, agentId: Number(agentId)}
    )

/**
 * The ceiling at `confirm`, a new agent of the current user in `confirm`, which asks to create a build
 * on the branch: the build is not created, the action waits for the approval of the current user.
 *
 * @param ontrack Client acting as the owner
 * @param branch Branch to create the build on
 * @param buildName Name of the build the agent asks for
 * @return `{id, summary, agent}` - the ID of the pending action, its summary, and the agent
 */
export const createPendingAgentAction = async (ontrack, branch, buildName) => {
    await ontrack.settings.agentWriteModes.saveSettings({mcp: 'CONFIRM'})
    const agent = await registerAgent(ontrack)
    await setAgentWriteMode(ontrack, agent.id, 'CONFIRM')
    const result = await callMcpTool(ontrack.connection, agent.token, 'create_build', {
        project: branch.project.name,
        branch: branch.name,
        name: buildName,
    })
    if (result.isError) {
        throw new Error(`The agent could not ask for the build: ${JSON.stringify(result)}`)
    }
    const pending = JSON.parse(result.content[0].text)
    if (pending.status !== 'pending') {
        throw new Error(`The action is not pending: ${JSON.stringify(pending)}`)
    }
    return {id: pending.id, summary: pending.summary, agent}
}

/**
 * Number of pending agent actions of the current user
 */
export const pendingAgentActionsCount = async (ontrack) => {
    const data = await graphQLCall(
        ontrack.connection,
        gql`
            query {
                agentActionsSummary {
                    pendingCount
                }
            }
        `
    )
    return data.agentActionsSummary.pendingCount
}

/**
 * Status of an agent action of the current user, from its history
 */
export const agentActionStatus = async (ontrack, id) => {
    const data = await graphQLCall(
        ontrack.connection,
        gql`
            query {
                agentActionsHistory {
                    id
                    status
                }
            }
        `
    )
    return data.agentActionsHistory.find(it => it.id === id)?.status
}
