import {Button} from "antd";
import {FaRegCommentDots} from "react-icons/fa";
import {useAIChat} from "@components/extension/ai/chat/aiChatContext";
import {useIsMacPlatform} from "@components/search/palette/platform";

/**
 * "Ask AI" in the header of the desktop UI (#2309), opening the drawer of the chat, with its
 * shortcut ⌘J / Ctrl+J. Hidden when the chat is not available to the user.
 */
export default function AskAIButton() {
    const {available, openChat} = useAIChat()
    const isMac = useIsMacPlatform()
    if (!available) return null
    return (
        <Button
            className="ot-search-button ot-navbar-ask-ai"
            onClick={openChat}
            aria-haspopup="dialog"
            aria-keyshortcuts={isMac ? 'Meta+J' : 'Control+J'}
            data-testid="ask-ai"
        >
            <FaRegCommentDots aria-hidden="true"/>
            <span className="ot-search-button-label">Ask AI</span>
            <kbd className="ot-kbd">{isMac ? '⌘J' : 'Ctrl J'}</kbd>
        </Button>
    )
}
