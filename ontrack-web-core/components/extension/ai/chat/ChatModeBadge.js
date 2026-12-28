import {useEffect, useState} from "react";
import Link from "next/link";
import {Tag, Tooltip} from "antd";
import {CHAT_MODE_PAGE, chatModeLabel} from "@components/extension/ai/chat/chatModel";
import {loadChatMode} from "@components/extension/ai/chat/ChatService";

/**
 * The effective write mode of the AI chat (#2311), in its header - the drawer and the full page -
 * linking to the profile, where the user sets it within the ceiling of the administrators.
 * Nothing when it cannot be read.
 */
export default function ChatModeBadge() {
    const [mode, setMode] = useState(null)
    useEffect(() => {
        let active = true
        loadChatMode().then(result => {
            if (active && result.mode) setMode(result.mode)
        })
        return () => {
            active = false
        }
    }, [])
    if (!mode) return null
    const color = mode === 'READ_ONLY' ? 'default' : mode === 'CONFIRM' ? 'warning' : 'error'
    return (
        <Tooltip title="What the assistant may change in Yontrack. Set it in your profile.">
            <Link href={CHAT_MODE_PAGE} data-testid="ai-chat-mode" aria-label={`Write mode of the chat: ${chatModeLabel(mode)}. Change it in your profile.`}>
                <Tag color={color} style={{marginInlineEnd: 0, cursor: 'pointer'}}>{chatModeLabel(mode)}</Tag>
            </Link>
        </Tooltip>
    )
}
