"use client"

/**
 * A window event telling the badge of the agent actions to count again, once an action was
 * approved or rejected (#2305). A window event rather than `EventsContext`, which the mobile
 * provider stack does not have: the badge lives in both UIs.
 */
export const AGENT_ACTIONS_CHANGED = 'yontrack:agent-actions-changed'

export const fireAgentActionsChanged = () => {
    if (typeof window !== 'undefined') {
        window.dispatchEvent(new Event(AGENT_ACTIONS_CHANGED))
    }
}
