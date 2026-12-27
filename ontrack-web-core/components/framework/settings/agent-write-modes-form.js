import SettingsForm from "@components/core/admin/settings/SettingsForm";
import {Form, Select} from "antd";
import {agentWriteModes} from "@components/extension/ai/agentWriteModesModel";

/**
 * The ceiling of the write modes of the agents, per channel (#2304)
 */
export default function AgentWriteModesForm({id, ...values}) {
    return (
        <>
            <SettingsForm id={id} values={values}>
                <Form.Item
                    name="mcp"
                    label="MCP server"
                    extra="Highest write mode an account may choose for the MCP server. Lowering it takes effect at once for every account. Confirm is not available yet: it behaves as read-only."
                >
                    <Select
                        aria-label="Ceiling of the MCP server"
                        options={agentWriteModes.map(it => ({value: it.value, label: it.label}))}
                        style={{minWidth: '20em'}}
                    />
                </Form.Item>
            </SettingsForm>
        </>
    )
}
