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

    async saveSettings({mcp = 'READ_ONLY'} = {}) {
        return this.doSaveSettings({
            id: 'agent-write-modes',
            values: {mcp},
        })
    }

    /**
     * Sets the write mode of the current user on the MCP channel
     */
    async setMode(mode) {
        return graphQLCallMutation(
            this.ontrack.connection,
            'setAgentWriteMode',
            gql`
                mutation SetAgentWriteMode($mode: AgentWriteMode!) {
                    setAgentWriteMode(input: {channel: MCP, mode: $mode}) {
                        errors {
                            message
                        }
                    }
                }
            `,
            {mode}
        )
    }
}
