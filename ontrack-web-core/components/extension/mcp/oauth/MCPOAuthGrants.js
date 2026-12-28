import {Alert, Button, Popconfirm, Space, Tag, Typography} from "antd";
import {FaBan, FaTrash} from "react-icons/fa";
import Table from "@components/common/table/Table";
import TimestampText, {weekDayFormat} from "@components/common/TimestampText";
import {useRefresh} from "@components/common/RefreshUtils";
import {useMutation, useQuery} from "@components/services/GraphQL";
import {
    mcpOAuthGrantsQuery,
    revokeMCPOAuthGrantMutation,
    revokeMCPOAuthGrantsMutation,
} from "@components/extension/mcp/oauth/mcpOAuthGraphQL";
import {clientHost} from "@components/extension/mcp/oauth/mcpOAuthModel";

const {Column} = Table

const NO_GRANT = []

const kindLabels = {
    CIMD: {label: "Metadata document", title: "The client identified itself by the URL of its metadata document (CIMD)"},
    DCR: {label: "Registered", title: "The client registered itself (Dynamic Client Registration)"},
}

/**
 * The MCP clients an account has authorized to act as itself (#2314) - the remembered consents of
 * the OAuth authorization server, with their revocation.
 *
 * @param accountId ID of the account, for an administrator - undefined for the current user
 * @param onChange Called after a revocation
 */
export default function MCPOAuthGrants({accountId, onChange}) {

    const [refreshState, refresh] = useRefresh()
    const onRevoked = () => {
        refresh()
        if (onChange) onChange()
    }

    const {data: grants, loading, error} = useQuery(mcpOAuthGrantsQuery, {
        variables: {accountId: accountId ?? null},
        deps: [accountId, refreshState],
        initialData: NO_GRANT,
        dataFn: data => data.mcpOAuthGrants,
    })

    const {mutate: revokeGrant, error: revokeError} = useMutation(revokeMCPOAuthGrantMutation, {
        userNodeName: 'revokeMCPOAuthGrant',
        onSuccess: onRevoked,
    })

    const {mutate: revokeGrants, loading: revokingAll, error: revokeAllError} = useMutation(revokeMCPOAuthGrantsMutation, {
        userNodeName: 'revokeMCPOAuthGrants',
        onSuccess: onRevoked,
    })

    const list = grants ?? NO_GRANT
    const anyError = error || revokeError || revokeAllError

    return (
        <Space orientation="vertical" className="ot-line" data-testid="mcp-oauth-grants">
            <Typography.Text type="secondary">
                The MCP clients authorized to act as {accountId ? "this account" : "you"}, within the write mode of the
                MCP server. Revoking a client ends its access at once; it must be approved again to come back.
            </Typography.Text>
            {anyError && <Alert type="error" title={anyError}/>}
            <Table
                dataSource={list}
                rowKey="id"
                pagination={false}
                loading={loading}
                locale={{emptyText: "No authorized client"}}
                footer={list.length > 0 ? () =>
                    <Popconfirm
                        title="Revoking all the authorized clients"
                        description="Every MCP client will lose its access at once. Do you want to revoke them all?"
                        onConfirm={() => revokeGrants({accountId: accountId ?? null})}
                    >
                        <Button
                            danger
                            icon={<FaBan aria-hidden={true}/>}
                            loading={revokingAll}
                            data-testid="mcp-oauth-grants-revoke-all"
                        >
                            Revoke all
                        </Button>
                    </Popconfirm> : undefined
                }
            >
                <Column
                    key="name"
                    title="Name"
                    render={(_, grant) =>
                        <Typography.Text data-testid={`mcp-oauth-grant-name-${grant.id}`}>
                            {grant.client.name}
                        </Typography.Text>
                    }
                />
                <Column
                    key="client"
                    title="Client"
                    render={(_, grant) =>
                        <Space orientation="vertical" size={0}>
                            <Typography.Text title={grant.client.clientId}>
                                {clientHost(grant.client.clientId) ?? grant.client.clientId}
                            </Typography.Text>
                            <Typography.Text type="secondary" title={grant.redirectUri}>
                                Back to {clientHost(grant.redirectUri) ?? grant.redirectUri}
                            </Typography.Text>
                        </Space>
                    }
                />
                <Column
                    key="kind"
                    title="Kind"
                    render={(_, grant) => {
                        const kind = kindLabels[grant.client.kind]
                        return <Tag title={kind?.title}>{kind?.label ?? grant.client.kind}</Tag>
                    }}
                />
                <Column
                    key="createdAt"
                    title="Authorized"
                    dataIndex="createdAt"
                    render={(value) => <TimestampText value={value} format={weekDayFormat}/>}
                />
                <Column
                    key="lastUsedAt"
                    title="Last used"
                    dataIndex="lastUsedAt"
                    render={(value) => <TimestampText value={value} format={weekDayFormat} empty="Never"/>}
                />
                <Column
                    key="actions"
                    title=""
                    render={(_, grant) =>
                        <Popconfirm
                            title="Revoking the client"
                            description={`${grant.client.name} will lose its access at once. Do you want to revoke it?`}
                            onConfirm={() => revokeGrant({id: grant.id})}
                        >
                            <Button
                                type="text"
                                icon={<FaTrash color="red" aria-hidden={true}/>}
                                title={`Revoke ${grant.client.name}`}
                                aria-label={`Revoke ${grant.client.name}`}
                                data-testid={`mcp-oauth-grant-revoke-${grant.id}`}
                            />
                        </Popconfirm>
                    }
                />
            </Table>
        </Space>
    )
}
