/**
 * The write modes of the agents (#2304, #2305), from the most to the least restrictive, with what
 * each one means.
 */
export const agentWriteModes = [
    {
        value: 'READ_ONLY',
        label: 'Read-only',
        description: 'Agents only read: no write tool is offered.',
    },
    {
        value: 'CONFIRM',
        label: 'Confirm',
        description: 'Each write waits for your approval, on the Agent actions page - or, for the AI chat, on a card of the conversation - before Yontrack runs it.',
    },
    {
        value: 'AUTO',
        label: 'Auto',
        description: 'Writes run at once, with your permissions, each one recorded as an agent action.',
    },
]

const rank = (mode) => agentWriteModes.findIndex(it => it.value === mode)

/**
 * Whether a mode is above a ceiling
 */
export const isAboveCeiling = (mode, ceiling) => rank(mode) > rank(ceiling)

/**
 * The definition of a mode
 */
export const agentWriteMode = (mode) => agentWriteModes.find(it => it.value === mode)

/**
 * Names of the channels
 */
export const agentChannelLabel = (channel) => {
    switch (channel) {
        case 'MCP':
            return 'MCP server'
        case 'CHAT':
            return 'AI chat'
        default:
            return channel
    }
}
