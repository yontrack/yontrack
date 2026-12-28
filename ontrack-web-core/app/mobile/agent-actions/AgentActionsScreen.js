"use client"

/**
 * The pending agent actions (#2305): the writes the agents asked for through
 * the MCP server - and the changes asked for in the AI chat (#2311) - waiting for the approval of the user - its own, and those of
 * the agents it owns.
 *
 * Approving from a phone is a primary use case of the confirm mode: an agent
 * runs on a laptop or in a pipeline, asks, and the user approves from wherever
 * they are. So the screen is the decision and nothing else - what, which tool,
 * how long is left, Approve or Reject, the arguments one tap away. No history
 * and no audit: those stay on the desktop page.
 *
 * Each action is a card rather than a row: the summary is a sentence, and two
 * 44px buttons need the width of the screen.
 */

import {useState} from "react"
import {Alert, Button, Card, Space, Typography} from "antd"
import {FaCheck, FaTimes} from "react-icons/fa"
import {useQuery} from "@components/services/GraphQL"
import MobileScreen from "@components/mobile/layout/MobileScreen"
import MobileAsyncContent from "@components/mobile/layout/MobileAsyncContent"
import MobileEmpty from "@components/mobile/layout/MobileEmpty"
import {pendingAgentActionsQuery} from "@components/extension/ai/actions/agentActionsGraphQL"
import {expiresIn, requester} from "@components/extension/ai/actions/agentActionsModel"
import useAgentActionDecision from "@components/extension/ai/actions/useAgentActionDecision"
import AgentActionArguments from "@components/extension/ai/actions/AgentActionArguments"
import {agentChannelLabel} from "@components/extension/ai/agentWriteModesModel"

export default function MobileAgentActionsScreen() {

    const [refresh, setRefresh] = useState(0)
    const state = useQuery(pendingAgentActionsQuery, {
        deps: [refresh],
        initialData: [],
        dataFn: data => data.pendingAgentActions,
    })
    const actions = state.data ?? []
    const decision = useAgentActionDecision({onDecided: () => setRefresh(refresh + 1)})

    return (
        <MobileScreen title="Agent actions" subtitle="Waiting for your approval">
            {
                decision.error &&
                <Alert type="error" showIcon title={decision.error} data-testid="mobile-agent-action-error"/>
            }
            <MobileAsyncContent
                state={state}
                errorMessage="The agent actions could not be loaded."
                isEmpty={actions.length === 0}
                empty={
                    <MobileEmpty
                        description="No agent action waits for your approval."
                        testId="mobile-agent-actions-empty"
                    />
                }
            >
                <Space orientation="vertical" size="middle" style={{width: '100%'}}>
                    {
                        actions.map(action =>
                            <MobileAgentAction
                                key={action.id}
                                action={action}
                                decision={decision}
                            />
                        )
                    }
                </Space>
            </MobileAsyncContent>
        </MobileScreen>
    )
}

function MobileAgentAction({action, decision}) {
    const [showArguments, setShowArguments] = useState(false)
    return (
        <Card size="small" data-testid={`mobile-agent-action-${action.id}`}>
            <Space orientation="vertical" size={8} style={{width: '100%'}}>
                <Typography.Text strong data-testid="mobile-agent-action-summary">{action.summary}</Typography.Text>
                <Typography.Text type="secondary" data-testid="mobile-agent-action-requester">
                    <Typography.Text code>{action.tool}</Typography.Text> - {requester(action)} - {agentChannelLabel(action.channel)}
                </Typography.Text>
                <Typography.Text type="secondary" data-testid="mobile-agent-action-expires">
                    Expires {expiresIn(action.expiresAt)}
                </Typography.Text>
                <Button
                    type="link"
                    style={{padding: 0, minHeight: 44}}
                    onClick={() => setShowArguments(!showArguments)}
                    aria-expanded={showArguments}
                    data-testid="mobile-agent-action-arguments-toggle"
                >
                    {showArguments ? 'Hide the arguments' : 'Show the arguments'}
                </Button>
                {showArguments && <AgentActionArguments action={action}/>}
                <Space style={{width: '100%'}} size={8}>
                    <Button
                        type="primary"
                        icon={<FaCheck/>}
                        style={{minHeight: 44}}
                        loading={decision.loading}
                        onClick={() => decision.approve(action.id)}
                        data-testid="mobile-agent-action-approve"
                        aria-label={`Approve: ${action.summary}`}
                    >
                        Approve
                    </Button>
                    <Button
                        danger
                        icon={<FaTimes/>}
                        style={{minHeight: 44}}
                        loading={decision.loading}
                        onClick={() => decision.reject(action.id)}
                        data-testid="mobile-agent-action-reject"
                        aria-label={`Reject: ${action.summary}`}
                    >
                        Reject
                    </Button>
                </Space>
            </Space>
        </Card>
    )
}
