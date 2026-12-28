import {useEffect, useRef, useState} from "react";
import {Alert, Button, Input, Select, Space, Spin, Tag, theme, Typography} from "antd";
import {FaChevronDown, FaChevronRight, FaCog, FaPaperPlane, FaPlus, FaTimes} from "react-icons/fa";
import LoadingContainer from "@components/common/LoadingContainer";
import CloseableAlert from "@components/common/CloseableAlert";
import dynamic from "next/dynamic";
import {chatItems, contextTypeLabel, hasPendingAction} from "@components/extension/ai/chat/chatModel";
import {ChatActionOutcome, ChatPendingAction} from "@components/extension/ai/chat/ChatAction";
import {hasTurn, lastStepNumber, mergeSteps, refusedByTurnsCap, TURNS_CAP} from "@components/dashboards/designer/assistant/designerConversation";
import {
    loadChat,
    loadContextName,
    pollConversation,
    sendChatMessage,
    startConversation,
} from "@components/extension/ai/chat/ChatService";

// Loaded with the first reply: Markdown is for the chat only
const ChatMarkdown = dynamic(() => import("@components/extension/ai/chat/ChatMarkdown"), {ssr: false})
// Loaded with the first chart (#2310)
const ChatChart = dynamic(() => import("@components/extension/ai/chat/ChatChart"), {ssr: false})

const formatTokens = (count) => {
    const value = Number(count ?? 0)
    if (value >= 1000000) return `${(value / 1000000).toFixed(value % 1000000 === 0 ? 0 : 1)}M`
    if (value >= 1000) return `${Math.round(value / 1000)}k`
    return String(value)
}

const contextKey = (context) => context ? `${context.type}:${context.id}` : null

/**
 * Tokens used today by the user, out of their daily budget.
 */
function DailyUsage({budget}) {
    if (!budget) return null
    return (
        <Typography.Text
            type={budget.exhausted ? "danger" : "secondary"}
            data-testid="ai-chat-budget"
            title={`${budget.used.toLocaleString('en-US')} of ${budget.budget.toLocaleString('en-US')} tokens used today. Renewed at midnight UTC.`}
            style={{fontSize: '0.85em'}}
        >
            {
                budget.exhausted
                    ? "Daily token budget used up until midnight UTC"
                    : `Today: ${formatTokens(budget.used)} / ${formatTokens(budget.budget)} tokens`
            }
        </Typography.Text>
    )
}

/**
 * A message of the user, with the page it was sent about.
 */
function UserMessage({item}) {
    const {token} = theme.useToken()
    return (
        <div style={{display: 'flex', flexDirection: 'column', alignItems: 'flex-end', gap: 2}}>
            <div
                data-testid="ai-chat-user-message"
                style={{
                    maxWidth: '90%',
                    padding: '6px 10px',
                    borderRadius: 8,
                    whiteSpace: 'pre-wrap',
                    background: token.colorPrimaryBg,
                }}
            >
                {item.text}
            </div>
            {
                item.context &&
                <Typography.Text type="secondary" style={{fontSize: '0.8em'}} data-testid="ai-chat-user-message-context">
                    About the {contextTypeLabel(item.context.type).toLowerCase()} #{item.context.id}
                </Typography.Text>
            }
        </div>
    )
}

/**
 * A reply of the model, in Markdown.
 */
function AssistantMessage({item}) {
    const {token} = theme.useToken()
    return (
        <div
            data-testid="ai-chat-reply"
            style={{
                maxWidth: '100%',
                padding: '6px 10px',
                borderRadius: 8,
                background: token.colorFillTertiary,
                overflowX: 'auto',
            }}
        >
            <ChatMarkdown text={item.text}/>
        </div>
    )
}

/**
 * The tools a reply called: one collapsed line with their names, expandable.
 */
function ToolsLine({item}) {
    const [expanded, setExpanded] = useState(false)
    const names = [...new Set(item.calls.map(call => call.name))].join(", ")
    return (
        <div data-testid="ai-chat-tools">
            <Button
                type="text"
                size="small"
                onClick={() => setExpanded(!expanded)}
                aria-expanded={expanded}
                data-testid="ai-chat-tools-toggle"
                icon={item.running ? <Spin size="small"/> : <FaCog aria-hidden={true}/>}
                style={{paddingInline: 4}}
            >
                <Typography.Text type="secondary" style={{fontSize: '0.9em'}} code>{names}</Typography.Text>
                {expanded ? <FaChevronDown aria-hidden={true}/> : <FaChevronRight aria-hidden={true}/>}
            </Button>
            {
                expanded &&
                <ul style={{margin: '2px 0 0 0', paddingLeft: 28, fontSize: '0.85em'}} data-testid="ai-chat-tools-details">
                    {item.calls.map(call => (
                        <li key={call.id}>
                            <Typography.Text code>{call.name}</Typography.Text>{" "}
                            <Typography.Text type={call.status === 'failed' ? "warning" : "secondary"}>
                                {
                                    call.status === 'running' ? "running…"
                                        : call.status === 'failed' ? `failed: ${call.message}`
                                            : call.status === 'pending' ? "waits for your approval"
                                                : "done"
                                }
                            </Typography.Text>
                        </li>
                    ))}
                </ul>
            }
        </div>
    )
}

/**
 * A conversation of the AI chat (#2309), in the drawer and on the full page.
 *
 * - The conversation is started with its first message, not when it is shown: showing it stores
 *   nothing. Its ID is then given to `onSessionChange`.
 * - Each message is sent with the page the user is on, shown as a chip above the composer, which the
 *   user may remove: the next messages are then sent without it, until another page is opened.
 * - A message starts a turn, which runs on the server: its steps are polled while the session is
 *   running. No streaming.
 * - The model is chosen before the first message, when several are configured.
 * - Reaching the cap on the turns offers a new conversation (`onNewConversation`), with the message
 *   the cap refused.
 * - No call failing breaks the page: a failure is shown in the conversation.
 * - A change waiting for the approval of the user (#2311) is a card, Approve or Decline: the decision
 *   starts a follow-up turn, which is then polled. While a change is pending, the conversation is
 *   polled more slowly, for a decision made on the page of the agent actions.
 *
 * @param sessionId Conversation to resume, none for a new one
 * @param onSessionChange Called with the ID of the conversation once it is started
 * @param onNewConversation Called, with a message to put back in the composer, to start a new one
 * @param pageContext `{type, id}` of the entity of the current page, if any
 * @param initialMessage Text of the composer to start with
 * @param pollInterval Time between two polls of a running turn, in milliseconds
 */
export default function ChatConversation({
                                             sessionId: initialSessionId,
                                             onSessionChange,
                                             onNewConversation,
                                             pageContext,
                                             initialMessage = "",
                                             pollInterval = 1000,
                                         }) {

    // `{availability}` once loaded, `{failed}` when the chat could not be loaded
    const [loaded, setLoaded] = useState(null)
    const [session, setSession] = useState(null)
    const [model, setModel] = useState(null)
    const [steps, setSteps] = useState([])
    const [budget, setBudget] = useState(null)
    const [failure, setFailure] = useState(null)
    const [message, setMessage] = useState(initialMessage)
    const [sending, setSending] = useState(false)
    const [polls, setPolls] = useState(0)
    // Page whose chip the user removed
    const [removedContext, setRemovedContext] = useState(null)
    // `{key, name}` of the entity of the chip
    const [contextName, setContextName] = useState(null)

    const bottom = useRef(null)
    const mounted = useRef(true)
    useEffect(() => {
        mounted.current = true
        return () => {
            mounted.current = false
        }
    }, [])

    useEffect(() => {
        let active = true
        const load = async () => {
            const result = await loadChat(initialSessionId)
            if (!active) return
            if (result.refusal) {
                setLoaded({failed: true})
                setFailure(result.refusal)
                return
            }
            setBudget(result.budget)
            if (result.session) {
                setSession(result.session)
                setModel(result.session.model)
                setSteps(mergeSteps([], result.session.steps))
            } else {
                setModel(result.availability?.defaultModel ?? null)
                if (initialSessionId) {
                    setFailure("This conversation no longer exists: a conversation is deleted after a time without activity.")
                }
            }
            setLoaded({availability: result.availability})
        }
        load()
        return () => {
            active = false
        }
    }, [initialSessionId])

    const pageKey = contextKey(pageContext)
    const activeContext = pageContext && removedContext !== pageKey ? pageContext : null

    useEffect(() => {
        if (!pageContext) return
        let active = true
        loadContextName(pageContext).then(name => {
            if (active) setContextName({key: contextKey(pageContext), name})
        })
        return () => {
            active = false
        }
        // The context changes only with its key
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [pageKey])

    const sessionId = session?.id
    const running = session?.state === 'RUNNING'
    const items = chatItems(steps)
    const waiting = !running && hasPendingAction(items)
    const polling = running || waiting

    // Polling of the running turn - and, more slowly, of a pending change
    useEffect(() => {
        if (!sessionId || !polling) return
        let active = true
        const timer = setTimeout(async () => {
            const result = await pollConversation(sessionId, lastStepNumber(steps))
            if (!active) return
            if (result.refusal) {
                setFailure(`The conversation could not be refreshed: ${result.refusal}`)
            } else if (!result.session) {
                setFailure("This conversation no longer exists.")
                setSession(null)
                setSteps([])
                return
            } else {
                setFailure(null)
                setSteps(previous => mergeSteps(previous, result.session.steps))
                setSession(result.session)
                setBudget(result.budget)
            }
            setPolls(count => count + 1)
        }, running ? pollInterval : pollInterval * 5)
        return () => {
            active = false
            clearTimeout(timer)
        }
        // The steps are read when the poll runs, and change only through it
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [sessionId, polling, polls])

    // Once a change is decided on its card, its follow-up turn is fetched at once
    const onActionDecided = async () => {
        if (!sessionId) return
        const result = await pollConversation(sessionId, lastStepNumber(steps))
        if (!mounted.current || result.refusal || !result.session) return
        setSteps(previous => mergeSteps(previous, result.session.steps))
        setSession(result.session)
        setBudget(result.budget)
    }

    useEffect(() => {
        bottom.current?.scrollIntoView?.({block: 'nearest'})
    }, [items.length, running])

    const send = async () => {
        const text = message.trim()
        if (!text || running || sending) return
        setSending(true)
        setFailure(null)
        try {
            let current = session
            if (!current) {
                const started = await startConversation(model)
                if (!mounted.current) return
                if (started.refusal) {
                    setFailure(started.refusal)
                    return
                }
                current = started.session
                setSession(current)
                onSessionChange?.(current.id)
            }
            const result = await sendChatMessage(current.id, text, activeContext)
            if (!mounted.current) return
            if (result.refusal) {
                setFailure(result.refusal)
            } else {
                setMessage("")
                setSession(result.session)
            }
        } finally {
            if (mounted.current) setSending(false)
        }
    }

    const ready = loaded && !loaded.failed
    const models = loaded?.availability?.models ?? []
    const maxMessageLength = loaded?.availability?.maxMessageLength ?? undefined
    const started = hasTurn(steps)
    const latestTurnsCap = items.filter(it => it.kind === 'cap' && it.cap === TURNS_CAP).pop()?.key
    const chipName = contextName?.key === pageKey ? contextName.name : null

    const renderItem = (item) => {
        switch (item.kind) {
            case "user":
                return <UserMessage key={item.key} item={item}/>
            case "assistant":
                return <AssistantMessage key={item.key} item={item}/>
            case "tools":
                return <ToolsLine key={item.key} item={item}/>
            case "chart":
                return <ChatChart key={item.key} item={item}/>
            case "action":
                return <ChatPendingAction key={item.key} item={item} onDecided={onActionDecided}/>
            case "outcome":
                return <ChatActionOutcome key={item.key} item={item}/>
            case "error":
                return (
                    <Alert
                        key={item.key}
                        type="error"
                        showIcon={true}
                        title="The assistant could not answer"
                        description={item.text}
                        data-testid="ai-chat-error"
                    />
                )
            case "cap":
                return (
                    <Alert
                        key={item.key}
                        type="warning"
                        showIcon={true}
                        title="The assistant stopped"
                        description={item.text}
                        data-testid="ai-chat-cap"
                        action={
                            item.key === latestTurnsCap && onNewConversation &&
                            <Button
                                type="primary"
                                size="small"
                                icon={<FaPlus aria-hidden={true}/>}
                                data-testid="ai-chat-cap-new-conversation"
                                disabled={running}
                                onClick={() => onNewConversation(refusedByTurnsCap(steps) ?? "")}
                            >
                                Start a new conversation
                            </Button>
                        }
                    />
                )
            default:
                return null
        }
    }

    return (
        <LoadingContainer loading={!loaded}>
            <div style={{display: 'flex', flexDirection: 'column', gap: 8, height: '100%', minHeight: 0}} data-testid="ai-chat-conversation">
                {
                    ready &&
                    <div data-testid="ai-chat-notice">
                        <CloseableAlert
                            id="ai-chat-provider-notice"
                            type="info"
                            message="Your messages, the page you are on and the Yontrack data the assistant reads are sent to the AI provider configured for Yontrack."
                        />
                    </div>
                }
                <div
                    role="log"
                    aria-label="Conversation with the assistant"
                    aria-live="polite"
                    style={{
                        display: 'flex',
                        flexDirection: 'column',
                        gap: 8,
                        flex: 1,
                        minHeight: 0,
                        overflowY: 'auto',
                    }}
                >
                    {
                        items.length === 0 && ready &&
                        <Typography.Text type="secondary" data-testid="ai-chat-empty">
                            Ask about the data of Yontrack: is a build ready, what changed since a deployment,
                            which validations fail most. The assistant reads it as you, and changes nothing
                            unless the write mode of the chat - in its header - allows it.
                        </Typography.Text>
                    }
                    {items.map(renderItem)}
                    {
                        running &&
                        <Typography.Text type="secondary" data-testid="ai-chat-running">
                            <Space size={6}><Spin size="small"/>The assistant is working…</Space>
                        </Typography.Text>
                    }
                    <div ref={bottom}/>
                </div>
                {
                    failure &&
                    <Alert type="error" showIcon={true} title={failure} data-testid="ai-chat-failure"/>
                }
                {
                    ready && activeContext &&
                    <div>
                        <Tag
                            data-testid="ai-chat-context"
                            title="The assistant is told which page you are on, with each message"
                            style={{display: 'inline-flex', alignItems: 'center', gap: 4, marginInlineEnd: 0}}
                        >
                            {contextTypeLabel(activeContext.type)} {chipName ?? `#${activeContext.id}`}
                            <Button
                                type="text"
                                size="small"
                                icon={<FaTimes aria-hidden={true}/>}
                                aria-label="Do not send this page with the next messages"
                                title="Do not send this page with the next messages"
                                data-testid="ai-chat-context-remove"
                                onClick={() => setRemovedContext(pageKey)}
                                style={{width: 18, height: 18, minWidth: 18}}
                            />
                        </Tag>
                    </div>
                }
                {
                    ready &&
                    <Space.Compact style={{width: '100%'}}>
                        <Input.TextArea
                            aria-label="Message to the assistant"
                            data-testid="ai-chat-message"
                            autoSize={{minRows: 1, maxRows: 6}}
                            placeholder="Ask about Yontrack…"
                            value={message}
                            maxLength={maxMessageLength}
                            onChange={e => setMessage(e.target.value)}
                            onPressEnter={e => {
                                if (!e.shiftKey) {
                                    e.preventDefault()
                                    send()
                                }
                            }}
                        />
                        <Button
                            type="primary"
                            icon={<FaPaperPlane aria-hidden={true}/>}
                            data-testid="ai-chat-send"
                            aria-label="Send"
                            title={running ? "The assistant is working on the previous message." : "Send (Enter)"}
                            loading={sending}
                            disabled={running || !message.trim()}
                            onClick={send}
                            style={{height: 'auto'}}
                        >
                            Send
                        </Button>
                    </Space.Compact>
                }
                {
                    ready &&
                    <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8}}>
                        {
                            started || models.length <= 1
                                ? <Typography.Text type="secondary" style={{fontSize: '0.85em'}} data-testid="ai-chat-model">
                                    Model: {session?.model ?? model}
                                </Typography.Text>
                                : <Space size={4} data-testid="ai-chat-model-select">
                                    <Typography.Text type="secondary" style={{fontSize: '0.85em'}}>
                                        <label htmlFor="ai-chat-model">Model</label>
                                    </Typography.Text>
                                    <Select
                                        id="ai-chat-model"
                                        size="small"
                                        value={model}
                                        options={models.map(it => ({value: it, label: it}))}
                                        disabled={sending || running || !!sessionId}
                                        onChange={setModel}
                                        style={{minWidth: '10em'}}
                                    />
                                </Space>
                        }
                        <DailyUsage budget={budget}/>
                    </div>
                }
            </div>
        </LoadingContainer>
    )
}
