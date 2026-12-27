import StandardPage from "@components/layouts/StandardPage";
import AgentActionsAuditView from "@components/extension/ai/actions/AgentActionsAuditView";

/**
 * *Agent actions audit* (#2305), from the information group of the user menu, for the holders of
 * `AgentActionsAudit`.
 */
export default function AgentActionsAuditPage() {
    return (
        <StandardPage pageTitle="Agent actions audit">
            <AgentActionsAuditView/>
        </StandardPage>
    )
}
