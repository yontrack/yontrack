import {Tag} from "antd";
import {agentActionStatus} from "@components/extension/ai/actions/agentActionsModel";

/**
 * The status of an agent action, as a tag. A display primitive shared with the mobile UI.
 */
export default function AgentActionStatusTag({status}) {
    const definition = agentActionStatus(status)
    return <Tag color={definition.color} data-testid="agent-action-status">{definition.label}</Tag>
}
