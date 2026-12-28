import {useState} from "react";
import {Alert, Button, Card, Select, Space, Typography} from "antd";
import {FaCheck, FaTimes} from "react-icons/fa";
import Table from "@components/common/table/Table";
import TimestampText from "@components/common/TimestampText";
import {useQuery} from "@components/services/GraphQL";
import {
    agentActionsHistoryQuery,
    pendingAgentActionsQuery
} from "@components/extension/ai/actions/agentActionsGraphQL";
import {agentActionStatuses, expiresIn, requester} from "@components/extension/ai/actions/agentActionsModel";
import AgentActionStatusTag from "@components/extension/ai/actions/AgentActionStatusTag";
import useAgentActionDecision from "@components/extension/ai/actions/useAgentActionDecision";
import AgentActionArguments from "@components/extension/ai/actions/AgentActionArguments";
import {agentChannelLabel} from "@components/extension/ai/agentWriteModesModel";

/**
 * *Agent actions* (#2305): the writes the agents asked for through the MCP server - and the AI chat
 * (#2311) - for the current user
 * and the agents it owns - those waiting for its approval, then the history of the last 7 days.
 *
 * @param highlight ID of an action to show first - the link an agent gives its user
 */
export default function AgentActionsView({highlight}) {
    const [refresh, setRefresh] = useState(0)
    const onDecided = () => setRefresh(refresh + 1)
    return (
        <Space orientation="vertical" className="ot-line" size="large">
            <PendingAgentActions highlight={highlight} refresh={refresh} onDecided={onDecided}/>
            <AgentActionsHistory refresh={refresh}/>
        </Space>
    )
}

function SessionLink({action}) {
    if (!action.agentSession) return null
    return action.agentSessionLink ?
        <Typography.Link href={action.agentSessionLink} target="_blank" rel="noopener noreferrer">
            {action.agentSession}
        </Typography.Link> :
        <Typography.Text>{action.agentSession}</Typography.Text>
}

const commonColumns = [
    {
        key: 'summary',
        title: 'Action',
        render: (_, action) => <Typography.Text data-testid="agent-action-summary">{action.summary}</Typography.Text>,
    },
    {
        key: 'tool',
        title: 'Tool',
        render: (_, action) => <Typography.Text code>{action.tool}</Typography.Text>,
    },
    {
        key: 'requester',
        title: 'Asked by',
        render: (_, action) => requester(action),
    },
    {
        key: 'channel',
        title: 'Channel',
        render: (_, action) => <Typography.Text data-testid="agent-action-channel">{agentChannelLabel(action.channel)}</Typography.Text>,
    },
    {
        key: 'client',
        title: 'Client',
        render: (_, action) => action.clientName,
    },
    {
        key: 'session',
        title: 'Agent session',
        render: (_, action) => <SessionLink action={action}/>,
    },
    {
        key: 'created',
        title: 'Requested at',
        render: (_, action) => <TimestampText value={action.created} format="YYYY MMM DD, HH:mm:ss"/>,
    },
]

function PendingAgentActions({highlight, refresh, onDecided}) {
    const {data: actions, loading, finished, error} = useQuery(pendingAgentActionsQuery, {
        deps: [refresh],
        initialData: [],
        dataFn: data => data.pendingAgentActions,
    })
    const decision = useAgentActionDecision({onDecided})

    // The highlighted action first
    const items = [...(actions ?? [])].sort((a, b) =>
        (b.id === highlight ? 1 : 0) - (a.id === highlight ? 1 : 0)
    )

    return (
        <Card title="Pending" size="small" data-testid="agent-actions-pending">
            <Space orientation="vertical" className="ot-line">
                {error && <Alert type="error" title={error}/>}
                {decision.error && <Alert type="error" title={decision.error} data-testid="agent-action-decision-error"/>}
                <Table
                    sticky={false}
                    rowKey="id"
                    loading={loading || !finished}
                    dataSource={items}
                    pagination={false}
                    locale={{emptyText: 'No agent action waits for your approval.'}}
                    rowClassName={action => action.id === highlight ? 'ot-agent-action-highlight' : ''}
                    onRow={action => ({'data-testid': `agent-action-pending-${action.id}`})}
                    expandable={{
                        expandedRowRender: action => <AgentActionArguments action={action}/>,
                    }}
                    columns={[
                        ...commonColumns,
                        {
                            key: 'expires',
                            title: 'Expires',
                            render: (_, action) => expiresIn(action.expiresAt),
                        },
                        {
                            key: 'decision',
                            title: 'Decision',
                            render: (_, action) => <Space>
                                <Button
                                    type="primary"
                                    icon={<FaCheck/>}
                                    loading={decision.loading}
                                    onClick={() => decision.approve(action.id)}
                                    data-testid="agent-action-approve"
                                    aria-label={`Approve: ${action.summary}`}
                                >
                                    Approve
                                </Button>
                                <Button
                                    danger
                                    icon={<FaTimes/>}
                                    loading={decision.loading}
                                    onClick={() => decision.reject(action.id)}
                                    data-testid="agent-action-reject"
                                    aria-label={`Reject: ${action.summary}`}
                                >
                                    Reject
                                </Button>
                            </Space>,
                        },
                    ]}
                />
            </Space>
        </Card>
    )
}

function AgentActionsHistory({refresh}) {
    const [status, setStatus] = useState(undefined)
    const {data: actions, loading, finished, error} = useQuery(agentActionsHistoryQuery, {
        variables: {status: status ?? null},
        deps: [refresh, status],
        initialData: [],
        dataFn: data => data.agentActionsHistory,
    })
    return (
        <Card
            title="History - last 7 days"
            size="small"
            data-testid="agent-actions-history"
            extra={
                <Select
                    allowClear
                    placeholder="Any status"
                    aria-label="Status of the actions"
                    data-testid="agent-actions-history-status"
                    style={{minWidth: '12em'}}
                    value={status}
                    onChange={setStatus}
                    options={agentActionStatuses.map(it => ({value: it.value, label: it.label}))}
                />
            }
        >
            {error && <Alert type="error" title={error}/>}
            <Table
                sticky={false}
                rowKey="id"
                loading={loading || !finished}
                dataSource={actions ?? []}
                pagination={false}
                locale={{emptyText: 'No agent action over the last 7 days.'}}
                onRow={action => ({'data-testid': `agent-action-history-${action.id}`})}
                expandable={{
                    expandedRowRender: action => <AgentActionArguments action={action} withOutcome={true}/>,
                }}
                columns={[
                    ...commonColumns,
                    {
                        key: 'status',
                        title: 'Status',
                        render: (_, action) => <AgentActionStatusTag status={action.status}/>,
                    },
                    {
                        key: 'decided',
                        title: 'Decided by',
                        render: (_, action) => action.decidedBy ?? (action.status === 'EXPIRED' || action.status === 'PENDING' ? '' : 'Auto mode'),
                    },
                ]}
            />
        </Card>
    )
}
