import {Form, Input, Select, Typography} from "antd";
import StandardTable from "@components/common/table/StandardTable";
import TimestampText from "@components/common/TimestampText";
import {agentActionsAuditQuery} from "@components/extension/ai/actions/agentActionsGraphQL";
import {agentActionStatuses, requester} from "@components/extension/ai/actions/agentActionsModel";
import AgentActionStatusTag from "@components/extension/ai/actions/AgentActionStatusTag";
import AgentActionArguments from "@components/extension/ai/actions/AgentActionArguments";

/**
 * *Agent actions audit* (#2305): everyone's agent actions over the retention period, filtered by
 * owner, agent, status and project. Read-only: an action is decided by its owner only, on their own
 * page. Behind the `AgentActionsAudit` function.
 */
export default function AgentActionsAuditView() {
    return (
        <StandardTable
            id="agent-actions-audit"
            query={agentActionsAuditQuery}
            queryNode="agentActionsAudit"
            size={20}
            rowKey="id"
            filterForm={[
                <Form.Item key="owner" name="owner" label="Owner">
                    <Input style={{width: '14em'}} aria-label="Owner"/>
                </Form.Item>,
                <Form.Item key="agent" name="agent" label="Agent">
                    <Input style={{width: '14em'}} aria-label="Agent"/>
                </Form.Item>,
                <Form.Item key="status" name="status" label="Status">
                    <Select
                        allowClear
                        aria-label="Status"
                        style={{width: '10em'}}
                        options={agentActionStatuses.map(it => ({value: it.value, label: it.label}))}
                    />
                </Form.Item>,
                <Form.Item key="project" name="project" label="Project">
                    <Input style={{width: '14em'}} aria-label="Project"/>
                </Form.Item>,
            ]}
            expandable={{
                expandedRowRender: action => <AgentActionArguments action={action} withOutcome={true}/>,
            }}
            columns={[
                {
                    key: 'created',
                    title: 'Requested at',
                    render: (_, action) => <TimestampText value={action.created} format="YYYY MMM DD, HH:mm:ss"/>,
                },
                {
                    key: 'summary',
                    title: 'Action',
                    render: (_, action) => action.summary,
                },
                {
                    key: 'tool',
                    title: 'Tool',
                    render: (_, action) => <Typography.Text code>{action.tool}</Typography.Text>,
                },
                {
                    key: 'project',
                    title: 'Project',
                    render: (_, action) => action.project,
                },
                {
                    key: 'requester',
                    title: 'Asked by',
                    render: (_, action) => requester(action),
                },
                {
                    key: 'owner',
                    title: 'Owner',
                    render: (_, action) => action.owner,
                },
                {
                    key: 'status',
                    title: 'Status',
                    render: (_, action) => <AgentActionStatusTag status={action.status}/>,
                },
                {
                    key: 'decided',
                    title: 'Decided by',
                    render: (_, action) => action.decidedBy,
                },
            ]}
        />
    )
}
