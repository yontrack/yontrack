import {useEffect, useRef, useState} from "react";
import {Alert, Button, Card, Input, Popconfirm, Select, Space, Spin, Tag, theme, Typography} from "antd";
import {FaCheck, FaExclamationTriangle, FaPaperPlane, FaPlus, FaTools} from "react-icons/fa";
import LoadingContainer from "@components/common/LoadingContainer";
import CloseableAlert from "@components/common/CloseableAlert";
import WidgetDesignerPreview from "@components/dashboards/designer/WidgetDesignerPreview";
import {
    conversationItems,
    hasTurn,
    lastStepNumber,
    mergeSteps,
    refusedByTurnsCap,
    TURNS_CAP,
    TURNS_LEFT_WARNING,
    turnsLeft,
} from "@components/dashboards/designer/assistant/designerConversation";
import {
    deleteSession,
    loadAssistant,
    pollSession,
    sendMessage,
    startSession,
} from "@components/dashboards/designer/assistant/DesignerAssistantService";

const formatTokens = (count) => Number(count ?? 0).toLocaleString('en-US')

/**
 * What remains of the daily budget of the user.
 */
function DailyBudget({budget}) {
    if (!budget) return null
    return (
        <Typography.Text
            type={budget.exhausted ? "danger" : "secondary"}
            data-testid="widget-designer-assistant-budget"
            title={`${formatTokens(budget.used)} of ${formatTokens(budget.budget)} tokens used today. Renewed at midnight UTC.`}
        >
            {
                budget.exhausted
                    ? "The daily token budget is used up until midnight UTC"
                    : `${formatTokens(budget.remaining)} tokens left today`
            }
        </Typography.Text>
    )
}

/**
 * A step of the conversation which is not a message: a tool, a proposal with problems.
 */
function StepLine({icon, children, testId, type = "secondary"}) {
    return (
        <Typography.Text type={type} data-testid={testId} style={{fontSize: '0.9em'}}>
            <Space size={6} align="start">
                {icon}
                <span>{children}</span>
            </Space>
        </Typography.Text>
    )
}

/**
 * A message, of the user or of the assistant.
 */
function Message({text, mine}) {
    const {token} = theme.useToken()
    return (
        <div style={{display: 'flex', justifyContent: mine ? 'flex-end' : 'flex-start'}}>
            <div
                data-testid={mine ? "widget-designer-assistant-user-message" : "widget-designer-assistant-reply"}
                style={{
                    maxWidth: '90%',
                    padding: '6px 10px',
                    borderRadius: 8,
                    whiteSpace: 'pre-wrap',
                    background: mine ? token.colorPrimaryBg : token.colorFillTertiary,
                }}
            >
                {text}
            </div>
        </div>
    )
}

/**
 * A valid proposal: its preview, and what accepting it does.
 */
function Proposal({item, accepted, latest, onAccept}) {
    const [shown, setShown] = useState(false)
    const previewed = latest || shown
    return (
        <Card
            size="small"
            title="Proposed widget definition"
            data-testid={`widget-designer-assistant-proposal-${item.id}`}
            extra={
                accepted
                    ? <Tag color="success" data-testid="widget-designer-assistant-accepted">Accepted</Tag>
                    : <Button
                        size="small"
                        type="primary"
                        icon={<FaCheck aria-hidden={true}/>}
                        data-testid="widget-designer-assistant-accept"
                        title="Replaces the query, the variables and the view of the draft with this proposal"
                        onClick={() => onAccept(item)}
                    >
                        Accept
                    </Button>
            }
        >
            {
                previewed
                    ? <WidgetDesignerPreview
                        idPrefix={`widget-designer-assistant-proposal-${item.id}-preview`}
                        name="Proposal"
                        query={item.proposal.query}
                        variables={item.proposal.variables}
                        view={item.proposal.view}
                    />
                    : <Button type="link" size="small" onClick={() => setShown(true)}>Show the preview</Button>
            }
        </Card>
    )
}

/**
 * The conversation with the widget-designer assistant, on the designer page (#2254).
 *
 * - One session per draft, started - or got back - with the first message, not when the page opens
 *   (#2265): opening the page stores nothing. A draft whose conversation was deleted by the
 *   retention says so - the server records it - until a new conversation starts.
 * - A message starts a turn, which runs on the server: its steps are polled as they are stored,
 *   while the session is running. No streaming.
 * - The draft is saved before each message: the assistant reads it as it is when it is called.
 * - A proposal is offered once it is valid; accepting it is the user's action (`onAccept`), which
 *   loads it into the editor, and saves the draft.
 * - The model is chosen only when several are configured, before the first message: it is the model
 *   the session is started with.
 * - A new conversation about the draft (#2264): from the alert of the cap on the turns, the message
 *   it refused being put back in the input, or from the header at any time once there is a turn,
 *   after a confirmation. The session is deleted; the next message starts a new one with the same
 *   model, from the draft as it is. When 5 turns or fewer are left, the area says how many.
 * - No call failing breaks the page: a failure is shown in the conversation area.
 *
 * @param draftId ID of the draft
 * @param onAccept Called with a proposal `{query, variables, view}` the user accepts
 * @param beforeSend Called, and waited for, before a message is sent: saving the draft
 * @param pollInterval Time between two polls of a running turn, in milliseconds
 */
export default function WidgetDesignerAssistant({draftId, onAccept, beforeSend, pollInterval = 1000}) {

    // `{availability, expired}` once loaded, `{failed}` when the assistant could not be loaded
    const [loaded, setLoaded] = useState(null)
    // The session, once started - by the first message
    const [session, setSession] = useState(null)
    // Model the next session starts with
    const [model, setModel] = useState(null)
    const [steps, setSteps] = useState([])
    const [budget, setBudget] = useState(null)
    const [failure, setFailure] = useState(null)
    const [message, setMessage] = useState("")
    const [sending, setSending] = useState(false)
    const [changingModel, setChangingModel] = useState(false)
    // A new conversation is being started
    const [renewing, setRenewing] = useState(false)
    // A new conversation was started: the area says so
    const [renewed, setRenewed] = useState(false)
    const [accepted, setAccepted] = useState([])
    // A poll is done: the next one is scheduled from there
    const [polls, setPolls] = useState(0)

    const bottom = useRef(null)
    // The calls of a message outlive the page when it is left meanwhile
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
            const result = await loadAssistant(draftId)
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
            }
            setLoaded({availability: result.availability, expired: !result.session && result.expired})
        }
        load()
        return () => {
            active = false
        }
    }, [draftId])

    const sessionId = session?.id
    const running = session?.state === 'RUNNING'

    // Polling of the running turn
    useEffect(() => {
        if (!sessionId || !running) return
        let active = true
        const timer = setTimeout(async () => {
            const result = await pollSession(sessionId, lastStepNumber(steps))
            if (!active) return
            if (result.refusal) {
                setFailure(`The conversation could not be refreshed: ${result.refusal}`)
            } else if (!result.session) {
                // Gone meanwhile: the next message starts a new one, from the draft as it is
                setSteps([])
                setSession(null)
                setAccepted([])
                setRenewed(false)
                setLoaded(previous => ({...previous, expired: true}))
                setBudget(result.budget)
                return
            } else {
                setFailure(null)
                setSteps(previous => mergeSteps(previous, result.session.steps))
                setSession(result.session)
                setBudget(result.budget)
            }
            setPolls(count => count + 1)
        }, pollInterval)
        return () => {
            active = false
            clearTimeout(timer)
        }
        // The steps are read when the poll runs, and change only through it
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [sessionId, running, polls])

    const items = conversationItems(steps)

    // The latest step in view
    useEffect(() => {
        bottom.current?.scrollIntoView?.({block: 'nearest'})
    }, [items.length, running])

    const send = async () => {
        const text = message.trim()
        if (!text || running || sending || renewing || changingModel) return
        setSending(true)
        setFailure(null)
        try {
            await beforeSend?.()
            // The first message starts the session
            let current = session
            if (!current) {
                const started = await startSession(draftId, model)
                if (!mounted.current) return
                if (started.refusal) {
                    setFailure(started.refusal)
                    return
                }
                current = started.session
                setSession(current)
                setLoaded(previous => ({...previous, expired: false}))
            }
            const result = await sendMessage(current.id, text)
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

    const changeModel = async (value) => {
        if (value === model) return
        // A session with no turn yet - its first message refused - was started with the previous model
        if (sessionId && session.model !== value) {
            setChangingModel(true)
            setFailure(null)
            try {
                const deleted = await deleteSession(sessionId)
                if (deleted.refusal) {
                    setFailure(deleted.refusal)
                    return
                }
                setSession(null)
                setSteps([])
            } finally {
                setChangingModel(false)
            }
        }
        setModel(value)
    }

    const renewConversation = async ({restore}) => {
        if (!sessionId || running || renewing) return
        setRenewing(true)
        setFailure(null)
        try {
            const deleted = await deleteSession(sessionId)
            if (deleted.refusal) {
                setFailure(deleted.refusal)
                return
            }
            // Same model for the next session, started by the next message
            setModel(session.model)
            setSession(null)
            setSteps([])
            setAccepted([])
            setRenewed(true)
            setLoaded(previous => ({...previous, expired: false}))
            const refused = restore ? refusedByTurnsCap(steps) : null
            if (refused) setMessage(previous => previous.trim() ? previous : refused)
        } finally {
            setRenewing(false)
        }
    }

    const accept = (item) => {
        setAccepted(previous => [...previous, item.id])
        onAccept?.(item.proposal)
    }

    // The conversation can be used: the assistant was loaded
    const ready = loaded && !loaded.failed
    const models = loaded?.availability?.models ?? []
    const severalModels = models.length > 1
    // No limit when the server gives none
    const maxMessageLength = loaded?.availability?.maxMessageLength ?? undefined
    const started = hasTurn(steps)
    const latestProposal = items.filter(it => it.kind === 'proposal' && it.status === 'valid').pop()?.key
    const latestTurnsCap = items.filter(it => it.kind === 'cap' && it.cap === TURNS_CAP).pop()?.key
    const capped = latestTurnsCap !== undefined
    const turnsRemaining = turnsLeft(session?.turns, loaded?.availability?.maxTurnsPerSession)
    const canRenew = sessionId && started && !running && !renewing

    const renderItem = (item) => {
        switch (item.kind) {
            case "user":
                return <Message key={item.key} text={item.text} mine={true}/>
            case "assistant":
                return <Message key={item.key} text={item.text} mine={false}/>
            case "tool":
                return (
                    <StepLine
                        key={item.key}
                        testId="widget-designer-assistant-tool"
                        type={item.status === 'failed' ? "warning" : "secondary"}
                        icon={item.status === 'running' ? <Spin size="small"/> : <FaTools aria-hidden={true}/>}
                    >
                        <span title={item.name}>{item.summary}</span>
                        {item.status === 'failed' && <>: {item.message}</>}
                    </StepLine>
                )
            case "proposal":
                if (item.status === 'checking') {
                    return (
                        <StepLine key={item.key} icon={<Spin size="small"/>} testId="widget-designer-assistant-checking-proposal">
                            Checking a proposal…
                        </StepLine>
                    )
                } else if (item.status === 'invalid') {
                    const count = item.problems.length
                    return (
                        <StepLine
                            key={item.key}
                            icon={<FaExclamationTriangle aria-hidden={true}/>}
                            testId="widget-designer-assistant-invalid-proposal"
                        >
                            <span title={item.problems.map(it => it.message).join('\n')}>
                                A proposal had {count === 1 ? "1 problem" : `${count} problems`}, sent back to the
                                assistant to fix.
                            </span>
                        </StepLine>
                    )
                } else {
                    return (
                        <Proposal
                            key={item.key}
                            item={item}
                            accepted={accepted.includes(item.id)}
                            latest={item.key === latestProposal}
                            onAccept={accept}
                        />
                    )
                }
            case "error":
                return (
                    <Alert
                        key={item.key}
                        type="error"
                        showIcon={true}
                        title="The assistant could not answer"
                        description={item.text}
                        data-testid="widget-designer-assistant-error"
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
                        data-testid="widget-designer-assistant-cap"
                        action={
                            item.key === latestTurnsCap &&
                            <Button
                                type="primary"
                                size="small"
                                icon={<FaPlus aria-hidden={true}/>}
                                data-testid="widget-designer-assistant-cap-new-conversation"
                                title="Deletes this conversation and starts a new one from the draft as it is, with your last message"
                                loading={renewing}
                                disabled={running}
                                onClick={() => renewConversation({restore: true})}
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
        <Card
            size="small"
            title="Assistant"
            extra={
                <Space>
                    <DailyBudget budget={budget}/>
                    {
                        ready &&
                        <Popconfirm
                            title="Start a new conversation?"
                            description="The current conversation is deleted. The new one starts from the draft as it is, and the assistant will not remember this one."
                            okText="Yes, start a new conversation"
                            cancelText="Cancel"
                            onConfirm={() => renewConversation({restore: false})}
                            disabled={!canRenew}
                        >
                            <Button
                                size="small"
                                icon={<FaPlus aria-hidden={true}/>}
                                data-testid="widget-designer-assistant-new-conversation"
                                title="Deletes this conversation and starts a new one from the draft as it is"
                                loading={renewing}
                                disabled={!canRenew}
                            >
                                New conversation
                            </Button>
                        </Popconfirm>
                    }
                </Space>
            }
        >
            <LoadingContainer loading={!loaded}>
                <Space orientation="vertical" style={{width: '100%'}}>
                    {
                        ready &&
                        <div data-testid="widget-designer-assistant-notice">
                            <CloseableAlert
                                id={`ai-assistant-provider-notice-${draftId}`}
                                type="info"
                                message="Your messages, this draft and the results of the queries the assistant runs - real Yontrack data - are sent to the AI provider configured for Yontrack."
                            />
                        </div>
                    }
                    {
                        loaded?.expired &&
                        <Alert
                            type="info"
                            showIcon={true}
                            title="The previous conversation about this draft no longer exists"
                            description="A conversation is deleted after a time without activity. Your next message starts a new one, from the draft as it is."
                            data-testid="widget-designer-assistant-expired"
                        />
                    }
                    {
                        renewed &&
                        <Alert
                            type="info"
                            showIcon={true}
                            closable={{onClose: () => setRenewed(false)}}
                            title="New conversation"
                            description="It starts from the draft as it is; the assistant does not remember the previous one."
                            data-testid="widget-designer-assistant-renewed"
                        />
                    }
                    {
                        severalModels && ready && (
                            started
                                ? <Typography.Text type="secondary" data-testid="widget-designer-assistant-session-model">
                                    Model: {session.model}
                                </Typography.Text>
                                : <Space data-testid="widget-designer-assistant-model">
                                    <Typography.Text type="secondary">
                                        <label htmlFor="widget-designer-assistant-model">Model</label>
                                    </Typography.Text>
                                    <Select
                                        id="widget-designer-assistant-model"
                                        value={model}
                                        options={models.map(model => ({value: model, label: model}))}
                                        loading={changingModel}
                                        disabled={changingModel || sending || running}
                                        onChange={changeModel}
                                        style={{minWidth: '12em'}}
                                    />
                                </Space>
                        )
                    }
                    <div
                        role="log"
                        aria-label="Conversation with the assistant"
                        aria-live="polite"
                        style={{
                            display: 'flex',
                            flexDirection: 'column',
                            gap: 8,
                            maxHeight: '60vh',
                            overflowY: 'auto',
                        }}
                    >
                        {
                            items.length === 0 && ready &&
                            <Typography.Text type="secondary">
                                Describe the widget you want: the assistant explores Yontrack, and proposes a
                                definition, which you accept into the draft - or not.
                            </Typography.Text>
                        }
                        {items.map(renderItem)}
                        {
                            running &&
                            <StepLine icon={<Spin size="small"/>} testId="widget-designer-assistant-running">
                                The assistant is working…
                            </StepLine>
                        }
                        <div ref={bottom}/>
                    </div>
                    {
                        failure &&
                        <Alert
                            type="error"
                            showIcon={true}
                            title={failure}
                            data-testid="widget-designer-assistant-failure"
                        />
                    }
                    {
                        sessionId && !capped && turnsRemaining !== null && turnsRemaining <= TURNS_LEFT_WARNING &&
                        <Typography.Text
                            type={turnsRemaining === 0 ? "warning" : "secondary"}
                            data-testid="widget-designer-assistant-turns-left"
                        >
                            {
                                turnsRemaining === 0
                                    ? "No turn left in this conversation: start a new one to go on"
                                    : `${turnsRemaining} ${turnsRemaining === 1 ? "turn" : "turns"} left in this conversation`
                            }
                        </Typography.Text>
                    }
                    {
                        ready &&
                        <Space.Compact style={{width: '100%'}}>
                            <Input.TextArea
                                aria-label="Message to the assistant"
                                data-testid="widget-designer-assistant-message"
                                autoSize={{minRows: 2, maxRows: 6}}
                                placeholder="A message to the assistant"
                                value={message}
                                maxLength={maxMessageLength}
                                showCount={maxMessageLength !== undefined}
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
                                data-testid="widget-designer-assistant-send"
                                aria-label="Send"
                                title={running ? "The assistant is working on the previous message." : "Send (Enter)"}
                                loading={sending}
                                disabled={running || renewing || changingModel || !message.trim()}
                                onClick={send}
                                style={{height: 'auto'}}
                            />
                        </Space.Compact>
                    }
                </Space>
            </LoadingContainer>
        </Card>
    )
}
