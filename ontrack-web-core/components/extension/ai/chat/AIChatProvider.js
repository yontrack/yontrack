import {useCallback, useEffect, useState} from "react";
import {useRouter} from "next/router";
import {Button, Drawer, Space, Tooltip} from "antd";
import {FaExpandAlt, FaPlus} from "react-icons/fa";
import {AIChatContext, useAIChatAvailability} from "@components/extension/ai/chat/aiChatContext";
import ChatConversation from "@components/extension/ai/chat/ChatConversation";
import ChatModeBadge from "@components/extension/ai/chat/ChatModeBadge";
import {CHAT_PAGE, chatPagePath, isChatShortcut, pageContext} from "@components/extension/ai/chat/chatModel";

/**
 * Mounts the drawer of the AI chat and its shortcut, ⌘J / Ctrl+J, on every desktop page - but on
 * the full page of the chat, which is the chat already. Nothing when the chat is not available.
 *
 * The drawer keeps its conversation while it is closed, and while the user goes from page to page:
 * each message is sent with the page the user is on then.
 */
export function AIChatProvider({children}) {

    const router = useRouter()
    const available = useAIChatAvailability()
    const [open, setOpen] = useState(false)
    // The conversation is mounted from the first opening on, and kept while the drawer is closed
    const [opened, setOpened] = useState(false)
    const [sessionId, setSessionId] = useState(null)
    // Changed to start a new conversation
    const [conversation, setConversation] = useState({key: 0, message: ""})

    const onChatPage = router.pathname === CHAT_PAGE || router.pathname?.startsWith(`${CHAT_PAGE}/`)
    const enabled = available && !onChatPage

    const openChat = useCallback(() => {
        setOpen(true)
        setOpened(true)
    }, [])

    useEffect(() => {
        if (!enabled) return
        const onKeyDown = (event) => {
            if (isChatShortcut(event)) {
                event.preventDefault()
                setOpen(wasOpen => !wasOpen)
                setOpened(true)
            }
        }
        document.addEventListener('keydown', onKeyDown)
        return () => document.removeEventListener('keydown', onKeyDown)
    }, [enabled])

    const newConversation = (message = "") => {
        setSessionId(null)
        setConversation(previous => ({key: previous.key + 1, message}))
    }

    const openFullPage = () => {
        setOpen(false)
        router.push(chatPagePath(sessionId))
    }

    return (
        <AIChatContext.Provider value={{available: enabled, openChat}}>
            {children}
            {
                enabled &&
                <Drawer
                    title="Ask AI"
                    placement="right"
                    size={480}
                    open={open}
                    onClose={() => setOpen(false)}
                    data-testid="ai-chat-drawer"
                    rootClassName="ot-ai-chat-drawer"
                    styles={{body: {display: 'flex', flexDirection: 'column', paddingTop: 12}}}
                    extra={
                        <Space size={4}>
                            {opened && <ChatModeBadge/>}
                            <Tooltip title="New conversation">
                                <Button
                                    type="text"
                                    icon={<FaPlus aria-hidden={true}/>}
                                    aria-label="New conversation"
                                    data-testid="ai-chat-drawer-new"
                                    onClick={() => newConversation()}
                                />
                            </Tooltip>
                            <Tooltip title="Open the full page">
                                <Button
                                    type="text"
                                    icon={<FaExpandAlt aria-hidden={true}/>}
                                    aria-label="Open the full page"
                                    data-testid="ai-chat-drawer-full-page"
                                    onClick={openFullPage}
                                />
                            </Tooltip>
                        </Space>
                    }
                >
                    {
                        opened
                            ? <ChatConversation
                                key={conversation.key}
                                sessionId={sessionId}
                                initialMessage={conversation.message}
                                onSessionChange={setSessionId}
                                onNewConversation={newConversation}
                                pageContext={pageContext(router)}
                            />
                            : null
                    }
                </Drawer>
            }
        </AIChatContext.Provider>
    )
}
