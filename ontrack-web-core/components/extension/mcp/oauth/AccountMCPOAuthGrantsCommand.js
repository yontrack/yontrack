import {useState} from "react";
import {Button, Modal} from "antd";
import {FaPlug} from "react-icons/fa";
import MCPOAuthGrants from "@components/extension/mcp/oauth/MCPOAuthGrants";

/**
 * The MCP clients authorized by an account, for an administrator on the account management page
 * (#2314): a dialog opened from the row, loading the grants only when asked for - not one query
 * per row of the page.
 *
 * @param account Account of the row
 */
export default function AccountMCPOAuthGrantsCommand({account}) {
    const [open, setOpen] = useState(false)
    const label = `Authorized MCP clients of ${account.fullName}`
    return (
        <>
            <Button
                type="text"
                icon={<FaPlug aria-hidden={true}/>}
                title={label}
                aria-label={label}
                onClick={() => setOpen(true)}
                data-testid={`account-mcp-oauth-grants-${account.id}`}
            />
            <Modal
                open={open}
                title={label}
                onCancel={() => setOpen(false)}
                footer={null}
                width={960}
                destroyOnHidden={true}
            >
                {open && <MCPOAuthGrants accountId={Number(account.id)}/>}
            </Modal>
        </>
    )
}
