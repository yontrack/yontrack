import {useRouter} from "next/router";
import StandardPage from "@components/layouts/StandardPage";
import AgentActionsView from "@components/extension/ai/actions/AgentActionsView";

/**
 * *Agent actions* (#2305), from the user menu, the badge of the top bar, and the link an agent gives
 * its user for a write waiting for approval (`?id=`, shown first).
 */
export default function AgentActionsPage() {
    const router = useRouter()
    return (
        <StandardPage pageTitle="Agent actions" loading={!router.isReady}>
            {
                router.isReady &&
                <AgentActionsView highlight={router.query.id}/>
            }
        </StandardPage>
    )
}
