import {useState} from "react";
import {Alert, Descriptions, Select, Space, Typography} from "antd";
import {gql} from "graphql-request";
import {useMutation, useQuery} from "@components/services/GraphQL";
import LoadingContainer from "@components/common/LoadingContainer";
import {
    agentChannelLabel,
    agentWriteMode,
    agentWriteModes,
    isAboveCeiling
} from "@components/extension/ai/agentWriteModesModel";

/**
 * The write mode of an account per channel (#2304): of the current user on its profile, or of an
 * agent on its page, for its owner and the administrators. A select limited by the ceiling set by
 * the administrators.
 *
 * @param agentId ID of the agent, undefined for the current user
 */
export default function AgentWriteModes({agentId}) {
    const [refresh, setRefresh] = useState(0)
    const {data: modes, loading, error} = useQuery(
        gql`
            query AgentWriteModes($agentId: Int) {
                agentWriteModes(agentId: $agentId) {
                    channel
                    mode
                    ceiling
                    effectiveMode
                }
            }
        `,
        {
            variables: {agentId},
            deps: [agentId, refresh],
            initialData: [],
            dataFn: data => data.agentWriteModes,
        }
    )

    return (
        <LoadingContainer loading={loading}>
            {error && <Alert type="error" title={error}/>}
            <Space orientation="vertical" className="ot-line">
                {
                    (modes ?? []).map(info =>
                        <AgentWriteModeChannel
                            key={info.channel}
                            info={info}
                            agentId={agentId}
                            onSaved={() => setRefresh(refresh + 1)}
                        />
                    )
                }
            </Space>
        </LoadingContainer>
    )
}

function AgentWriteModeChannel({info, agentId, onSaved}) {
    const {mutate, loading, error} = useMutation(
        gql`
            mutation SetAgentWriteMode($channel: AgentChannel!, $mode: AgentWriteMode!, $agentId: Int) {
                setAgentWriteMode(input: {channel: $channel, mode: $mode, agentId: $agentId}) {
                    errors {
                        message
                    }
                }
            }
        `,
        {
            userNodeName: 'setAgentWriteMode',
            onSuccess: onSaved,
        }
    )

    const testId = `agent-write-mode-${info.channel}`
    const options = agentWriteModes.map(it => ({
        value: it.value,
        label: isAboveCeiling(it.value, info.ceiling) ? `${it.label} - above the ceiling` : it.label,
        disabled: isAboveCeiling(it.value, info.ceiling),
    }))

    return (
        <Space orientation="vertical" className="ot-line">
            <Descriptions
                column={1}
                items={[
                    {
                        key: 'mode',
                        label: agentChannelLabel(info.channel),
                        children: <Space orientation="vertical">
                            <Select
                                data-testid={testId}
                                aria-label={`Write mode of the ${agentChannelLabel(info.channel)}`}
                                value={info.mode}
                                options={options}
                                loading={loading}
                                style={{minWidth: '20em'}}
                                onChange={mode => mutate({channel: info.channel, mode, agentId})}
                            />
                            <Typography.Text type="secondary" data-testid={`${testId}-description`}>
                                {agentWriteMode(info.mode)?.description}
                            </Typography.Text>
                        </Space>,
                    },
                    {
                        key: 'ceiling',
                        label: 'Ceiling',
                        children: <Typography.Text data-testid={`${testId}-ceiling`}>
                            {agentWriteMode(info.ceiling)?.label}, set by the administrators
                        </Typography.Text>,
                    },
                    {
                        key: 'effective',
                        label: 'In effect',
                        children: <Typography.Text data-testid={`${testId}-effective`}>
                            {agentWriteMode(info.effectiveMode)?.label}
                        </Typography.Text>,
                    },
                ]}
            />
            {error && <Alert type="error" title={error}/>}
        </Space>
    )
}
