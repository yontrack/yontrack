import {useRouter} from "next/router";
import StandardPage from "@components/layouts/StandardPage";
import ChatPageView from "@components/extension/ai/chat/ChatPageView";
import ChatModeBadge from "@components/extension/ai/chat/ChatModeBadge";

/**
 * The full page of the AI chat (#2309): `/ai/chat` for a new conversation, `/ai/chat/<id>` for one
 * of the user's conversations - where "Open the full page" of the drawer leads.
 */
export default function AIChatPage() {
    const router = useRouter()
    const sessionId = router.query.id?.[0] ?? null
    return (
        <StandardPage
            pageTitle="Ask AI"
            loading={!router.isReady}
            additionalCommands={[<ChatModeBadge key="mode"/>]}
        >
            {
                router.isReady &&
                <ChatPageView sessionId={sessionId}/>
            }
        </StandardPage>
    )
}
