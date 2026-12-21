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
 * - One session per draft, started - or got back - when the page opens. A draft reopened with no
 *   session left lost its conversation to the retention: the page says so, and the new session
 *   starts from the draft as it is.
 * - A message starts a turn, which runs on the server: its steps are polled as they are stored,
 *   while the session is running. No streaming.
 * - The draft is saved before each message: the assistant reads it as it is when it is called.
 * - A proposal is offered once it is valid; accepting it is the user's action (`onAccept`), which
 *   loads it into the editor, and saves the draft.
 * - The model is chosen only when several are configured, before the first message: the session
 *   is then started again with the other model.
 * - A new conversation about the draft (#2264): from the alert of the cap on the turns, the message
 *   it refused being put back in the input, or from the header at any time once there is a turn,
 *   after a confirmation. The session is deleted, and a new one started with the same model, from
 *   the draft as it is. When 5 turns or fewer are left, the area says how many.
 * - No call failing breaks the page: a failure is shown in the conversation area.
 *
 * @param draftId ID of the draft
 * @param resumed If the page was opened on an existing draft, rather than on a new one
 * @param onAccept Called with a proposal `{query, variables, view}` the user accepts
 * @param beforeSend Called, and waited for, before a message is sent: saving the draft
 * @param pollInterval Time between two polls of a running turn, in milliseconds
 */
export default function WidgetDesignerAssistant({draftId, resumed, onAccept, beforeSend, pollInterval = 1000}) {

    // `{availability, session, expired}` once loaded
    const [loaded, setLoaded] = useState(null)
    const [session, setSession] = useState(null)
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
    // `{model, restore}` when a new conversation could not be started: a retry starts it again
    const [retry, setRetry] = useState(null)
    const [accepted, setAccepted] = useState([])
    // A poll is done: the next one is scheduled from there
    const [polls, setPolls] = useState(0)

    const bottom = useRef(null)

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
                setSteps(mergeSteps([], result.session.steps))
                setLoaded({availability: result.availability, expired: false})
            } else {
                const started = await startSession(draftId, null)
                if (!active) return
                if (started.refusal) {
                    setFailure(started.refusal)
                } else {
                    setSession(started.session)
                }
                setLoaded({availability: result.availability, expired: resumed === true})
            }
        }
        load()
        return () => {
            active = false
        }
    }, [draftId, resumed])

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
                // Gone meanwhile: a new one starts from the draft as it is
                setSteps([])
                const started = await startSession(draftId, null)
                if (!active) return
                setSession(started.session ?? null)
                if (started.refusal) setFailure(started.refusal)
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
        if (!text || !sessionId || running || sending) return
        setSending(true)
        setFailure(null)
        try {
            await beforeSend?.()
            const result = await sendMessage(sessionId, text)
            if (result.refusal) {
                setFailure(result.refusal)
            } else {
                setMessage("")
                setSession(result.session)
            }
        } finally {
            setSending(false)
        }
    }

    const changeModel = async (model) => {
        if (!sessionId || model === session.model) return
        setChangingModel(true)
        setFailure(null)
        try {
            const deleted = await deleteSession(sessionId)
            if (deleted.refusal) {
                setFailure(deleted.refusal)
                return
            }
            const started = await startSession(draftId, model)
            if (started.refusal) {
                setFailure(started.refusal)
                setSession(null)
            } else {
                setSession(started.session)
                setSteps([])
            }
        } finally {
            setChangingModel(false)
        }
    }

    /**
     * Starts the new conversation, once the previous one is deleted.
     *
     * @param model Model of the previous conversation
     * @param restore Message to put back in the input, if any - not over a message being typed
     */
    const startNewConversation = async (model, restore) => {
        const started = await startSession(draftId, model)
        if (started.refusal) {
            setFailure(started.refusal)
            setRetry({model, restore})
        } else {
            setRetry(null)
            setSession(started.session)
            setRenewed(true)
            setLoaded(previous => ({...previous, expired: false}))
            if (restore) setMessage(previous => previous.trim() ? previous : restore)
        }
    }

    const renewConversation = async ({restore}) => {
        if (!sessionId || running || renewing) return
        setRenewing(true)
        setFailure(null)
        try {
            const model = session.model
            const deleted = await deleteSession(sessionId)
            if (deleted.refusal) {
                setFailure(deleted.refusal)
                return
            }
            setSession(null)
            setSteps([])
            setAccepted([])
            setRenewed(false)
            await startNewConversation(model, restore ? refusedByTurnsCap(steps) : null)
        } finally {
            setRenewing(false)
        }
    }

    const retryNewConversation = async () => {
        if (!retry || renewing) return
        setRenewing(true)
        setFailure(null)
        try {
            await startNewConversation(retry.model, retry.restore)
        } finally {
            setRenewing(false)
        }
    }

    const accept = (item) => {
        setAccepted(previous => [...previous, item.id])
        onAccept?.(item.proposal)
    }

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
                        loaded && !loaded.failed &&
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
                        sessionId &&
                        <div data-testid="widget-designer-assistant-notice">
                            <CloseableAlert
                                id={`ai-assistant-provider-notice-${sessionId}`}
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
                            description="A conversation is deleted after a time without activity. This new one starts from the draft as it is."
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
                        severalModels && sessionId && (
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
                                        value={session.model}
                                        options={models.map(model => ({value: model, label: model}))}
                                        loading={changingModel}
                                        disabled={changingModel}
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
                            items.length === 0 && sessionId &&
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
                            action={
                                retry &&
                                <Button
                                    size="small"
                                    data-testid="widget-designer-assistant-retry"
                                    loading={renewing}
                                    onClick={retryNewConversation}
                                >
                                    Retry
                                </Button>
                            }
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
                        sessionId &&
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
                                disabled={running || !message.trim()}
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
