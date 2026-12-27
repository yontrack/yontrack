import {Space, Typography} from "antd";

/**
 * The arguments of an agent action - what runs on approval - as JSON, and, once it ran, its result
 * or its error. A display primitive shared with the mobile UI.
 *
 * @param action The action
 * @param withOutcome Whether to show the result or the error too
 */
export default function AgentActionArguments({action, withOutcome = false}) {
    return (
        <Space orientation="vertical" className="ot-line" data-testid="agent-action-arguments">
            <Typography.Text strong>Arguments</Typography.Text>
            <pre className="ot-agent-action-json">{JSON.stringify(action.arguments ?? {}, null, 2)}</pre>
            {
                withOutcome && action.result &&
                <>
                    <Typography.Text strong>Result</Typography.Text>
                    <pre className="ot-agent-action-json">{action.result}</pre>
                </>
            }
            {
                withOutcome && action.error &&
                <>
                    <Typography.Text strong>Error</Typography.Text>
                    <Typography.Text type="danger">{action.error}</Typography.Text>
                </>
            }
        </Space>
    )
}
