import MobileAgentActionsScreen from "./AgentActionsScreen"

/**
 * The agent actions waiting for the approval of the user (#2305). Reached from the badge of the
 * header, and from the desktop `/extension/ai/agent-actions` - the link an agent gives its user -
 * through the route map.
 */
export default function MobileAgentActionsPage() {
    return <MobileAgentActionsScreen/>
}
