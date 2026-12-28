import {AbstractSettings} from "@ontrack/AbstractSettings";
import {graphQLCallMutation} from "@ontrack/graphql";
import {gql} from "graphql-request";

/**
 * The ceiling of the write modes of the agents (#2304), and the mode of the current user.
 */
export class AgentWriteModeSettings extends AbstractSettings {
    constructor(ontrack) {
        super(ontrack)
    }

    async saveSettings({mcp = 'READ_ONLY', chat = 'READ_ONLY'} = {}) {
        return this.doSaveSettings({
            id: 'agent-write-modes',
            values: {mcp, chat},
        })
    }

    /**
     * Sets the write mode of the current user on a channel, the MCP one by default
     */
    async setMode(mode, channel = 'MCP') {
        return graphQLCallMutation(
            this.ontrack.connection,
            'setAgentWriteMode',
            gql`
                mutation SetAgentWriteMode($mode: AgentWriteMode!, $channel: AgentChannel!) {
                    setAgentWriteMode(input: {channel: $channel, mode: $mode}) {
                        errors {
                            message
                        }
                    }
                }
            `,
            {mode, channel}
        )
    }
}
