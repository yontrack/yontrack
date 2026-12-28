import {useEffect, useState} from "react";
import {useRouter} from "next/router";
import {Alert, Button, Col, Popconfirm, Row, Typography, theme} from "antd";
import {FaPlus, FaTimes} from "react-icons/fa";
import ItemList from "@components/common/ItemList";
import LoadingContainer from "@components/common/LoadingContainer";
import ChatConversation from "@components/extension/ai/chat/ChatConversation";
import {useAIChatAvailability} from "@components/extension/ai/chat/aiChatContext";
import {chatPagePath, groupConversations} from "@components/extension/ai/chat/chatModel";
import {deleteConversation, loadConversations} from "@components/extension/ai/chat/ChatService";

/**
 * The conversations of the user, by Today, Last 7 days and Older, each with its deletion.
 */
function ConversationList({conversations, selected, onSelect, onDelete, onNew}) {
    const {token} = theme.useToken()
    const groups = groupConversations(conversations)
    return (
        <div data-testid="ai-chat-conversations" style={{display: 'flex', flexDirection: 'column', gap: 8}}>
            <Button icon={<FaPlus aria-hidden={true}/>} onClick={onNew} data-testid="ai-chat-page-new" block>
                New conversation
            </Button>
            {
                groups.length === 0 &&
                <Typography.Text type="secondary">No conversation yet.</Typography.Text>
            }
            {groups.map(group => (
                <div key={group.label}>
                    <Typography.Text type="secondary" strong style={{fontSize: '0.85em'}}>{group.label}</Typography.Text>
                    <ItemList size="small">
                        {group.items.map(conversation => (
                            <ItemList.Item
                                key={conversation.id}
                                data-testid={`ai-chat-conversation-${conversation.id}`}
                                style={conversation.id === selected ? {background: token.colorPrimaryBg} : undefined}
                                title={
                                    <a
                                        href={chatPagePath(conversation.id)}
                                        onClick={(e) => {
                                            e.preventDefault()
                                            onSelect(conversation.id)
                                        }}
                                        aria-current={conversation.id === selected ? "page" : undefined}
                                        title={conversation.title ?? "New conversation"}
                                        style={{display: 'block', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap'}}
                                    >
                                        {conversation.title ?? "New conversation"}
                                    </a>
                                }
                                actions={[
                                    <Popconfirm
                                        key="delete"
                                        title="Delete this conversation?"
                                        okText="Delete"
                                        cancelText="Cancel"
                                        onConfirm={() => onDelete(conversation.id)}
                                    >
                                        <Button
                                            type="text"
                                            size="small"
                                            icon={<FaTimes aria-hidden={true}/>}
                                            aria-label={`Delete the conversation ${conversation.title ?? ""}`}
                                            data-testid={`ai-chat-conversation-delete-${conversation.id}`}
                                        />
                                    </Popconfirm>
                                ]}
                            />
                        ))}
                    </ItemList>
                </div>
            ))}
            <Typography.Text type="secondary" style={{fontSize: '0.8em'}}>
                Only you see your conversations. One is deleted after a time without activity.
            </Typography.Text>
        </div>
    )
}

/**
 * The full page of the AI chat (#2309): the conversations of the user on the left, one of them on
 * the right - a new one when none is selected. The URL follows the conversation shown.
 *
 * @param sessionId Conversation of the URL, if any
 */
export default function ChatPageView({sessionId}) {
    const router = useRouter()
    const available = useAIChatAvailability()
    const [conversations, setConversations] = useState(null)
    const [failure, setFailure] = useState(null)
    const [refresh, setRefresh] = useState(0)
    // What is shown on the right; `key` remounts it on a selection
    const [shown, setShown] = useState({key: 0, sessionId, message: ""})

    useEffect(() => {
        let active = true
        loadConversations().then(result => {
            if (!active) return
            if (result.refusal) {
                setFailure(result.refusal)
            } else {
                setFailure(null)
                setConversations(result.sessions)
            }
        })
        return () => {
            active = false
        }
    }, [refresh])

    const show = (id, message = "") => {
        setShown(previous => ({key: previous.key + 1, sessionId: id, message}))
        router.replace(chatPagePath(id), undefined, {shallow: true})
    }

    const onDelete = async (id) => {
        const result = await deleteConversation(id)
        if (result.refusal) {
            setFailure(result.refusal)
            return
        }
        if (id === shown.sessionId) show(null)
        setRefresh(count => count + 1)
    }

    const onSessionChange = (id) => {
        // Started here: the URL follows, the conversation stays mounted
        setShown(previous => ({...previous, sessionId: id}))
        router.replace(chatPagePath(id), undefined, {shallow: true})
        setRefresh(count => count + 1)
    }

    return (
        <LoadingContainer loading={conversations === null && !failure}>
            {
                failure && !available &&
                <Alert type="warning" showIcon={true} title="The AI chat is not available to you" description={failure} data-testid="ai-chat-unavailable"/>
            }
            {
                failure && available &&
                <Alert type="error" showIcon={true} title={failure} data-testid="ai-chat-page-failure"/>
            }
            {
                conversations !== null &&
                <Row gutter={16} wrap={false} style={{height: 'calc(100vh - 180px)'}}>
                    <Col flex="280px" style={{overflowY: 'auto', height: '100%'}}>
                        <ConversationList
                            conversations={conversations}
                            selected={shown.sessionId}
                            onSelect={(id) => show(id)}
                            onDelete={onDelete}
                            onNew={() => show(null)}
                        />
                    </Col>
                    <Col flex="auto" style={{height: '100%', minWidth: 0, maxWidth: 900}} data-testid="ai-chat-page-conversation">
                        <ChatConversation
                            key={shown.key}
                            sessionId={shown.sessionId}
                            initialMessage={shown.message}
                            onSessionChange={onSessionChange}
                            onNewConversation={(message) => show(null, message)}
                            pageContext={null}
                        />
                    </Col>
                </Row>
            }
        </LoadingContainer>
    )
}
