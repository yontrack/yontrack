/**
 * The agent actions (#2305): the writes the agents asked for through the MCP server. Pure functions,
 * shared by the desktop pages and the mobile screen.
 */

/**
 * The statuses of an action, in the order of its life
 */
export const agentActionStatuses = [
    {value: 'PENDING', label: 'Pending', color: 'gold'},
    {value: 'APPROVED', label: 'Approved', color: 'blue'},
    {value: 'REJECTED', label: 'Rejected', color: 'default'},
    {value: 'EXPIRED', label: 'Expired', color: 'default'},
    {value: 'EXECUTED', label: 'Executed', color: 'green'},
    {value: 'FAILED', label: 'Failed', color: 'red'},
]

/**
 * The definition of a status - its value as label for an unknown one
 */
export const agentActionStatus = (value) =>
    agentActionStatuses.find(it => it.value === value) ?? {value, label: value, color: 'default'}

/**
 * A date of the API - UTC, ISO 8601, with no zone - as a `Date`
 */
export const parseUtc = (value) => {
    if (!value) return null
    return new Date(/[zZ]|[+-]\d{2}:?\d{2}$/.test(value) ? value : `${value}Z`)
}

/**
 * How long a pending action has left, for a human: "in 9 min", "in less than a minute", "expired"
 *
 * @param expiresAt UTC, ISO 8601
 * @param now Current time, in milliseconds
 */
export const expiresIn = (expiresAt, now = Date.now()) => {
    const expiry = parseUtc(expiresAt)
    if (!expiry) return ''
    const ms = expiry.getTime() - now
    if (ms <= 0) return 'expired'
    const minutes = Math.floor(ms / 60000)
    if (minutes < 1) return 'in less than a minute'
    if (minutes < 60) return `in ${minutes} min`
    const hours = Math.floor(minutes / 60)
    if (hours < 48) return `in ${hours} h`
    return `in ${Math.floor(hours / 24)} days`
}

/**
 * The count the badge of the top bar shows: none when no agent channel is available, or when nothing
 * is pending
 *
 * @param summary `agentActionsSummary`
 * @return The count, 0 for no badge
 */
export const badgeCount = (summary) =>
    summary?.available ? (summary.pendingCount ?? 0) : 0

/**
 * Who asked for an action: the agent, with its owner, or the person
 */
export const requester = (action) =>
    action.agent ? `${action.accountName} (agent of ${action.owner})` : action.accountName

/** Path of the page of the agent actions, on the desktop UI */
export const AGENT_ACTIONS_PAGE = '/extension/ai/agent-actions'

/** Path of the audit of the agent actions, on the desktop UI */
export const AGENT_ACTIONS_AUDIT_PAGE = '/extension/ai/agent-actions-audit'
