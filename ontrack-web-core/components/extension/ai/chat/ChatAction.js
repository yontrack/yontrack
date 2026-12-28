import {useEffect, useState} from "react";
import {Alert, Button, Space, theme, Typography} from "antd";
import {FaCheck, FaExclamationTriangle, FaTimes} from "react-icons/fa";
import useAgentActionDecision from "@components/extension/ai/actions/useAgentActionDecision";
import {expiresIn} from "@components/extension/ai/actions/agentActionsModel";
import {actionArguments, isExpired} from "@components/extension/ai/chat/chatModel";

/**
 * The arguments of a change, one per line: what runs on approval.
 */
function ActionArguments({action}) {
    const {token} = theme.useToken()
    const lines = actionArguments(action)
    if (lines.length === 0) return null
    return (
        <dl
            data-testid="ai-chat-action-arguments"
            style={{
                display: 'grid',
                gridTemplateColumns: 'max-content 1fr',
                columnGap: 12,
                rowGap: 2,
                margin: '8px 0',
                padding: '6px 8px',
                fontSize: '0.85em',
                background: token.colorBgContainer,
                border: `1px solid ${token.colorBorderSecondary}`,
                borderRadius: 6,
            }}
        >
            {lines.map(line => (
                <div key={line.name} style={{display: 'contents'}}>
                    <dt style={{color: token.colorTextSecondary}}>{line.name}</dt>
                    <dd style={{margin: 0, overflowWrap: 'anywhere'}}>{line.value}</dd>
                </div>
            ))}
        </dl>
    )
}

/**
 * The time left before a pending change expires, refreshed every few seconds.
 */
function useNow(active) {
    const [now, setNow] = useState(() => Date.now())
    useEffect(() => {
        if (!active) return
        const timer = setInterval(() => setNow(Date.now()), 5000)
        return () => clearInterval(timer)
    }, [active])
    return now
}

/**
 * A change of the AI chat waiting for the approval of the user (#2311): what it does, with which
 * arguments, Approve or Decline, and the time left. Approved, Yontrack runs the stored call - not the
 * model - and the outcome starts a follow-up turn. Expired, it says so, and nothing runs.
 *
 * @param item Item `action` of `chatItems`
 * @param onDecided Called once the user decided, for the conversation to fetch its follow-up turn
 */
export function ChatPendingAction({item, onDecided}) {
    const {token} = theme.useToken()
    const action = item.action
    const pending = action?.status === 'PENDING'
    const now = useNow(pending)
    const decision = useAgentActionDecision({onDecided})

    if (!action) {
        return (
            <Typography.Text type="secondary" data-testid="ai-chat-action-gone">
                This change is no longer recorded.
            </Typography.Text>
        )
    }

    const expired = action.status === 'EXPIRED' || (pending && isExpired(action, now))
    if (expired) {
        return (
            <Alert
                type="info"
                showIcon={true}
                data-testid="ai-chat-action-expired"
                title={<>Expired · <Typography.Text code>{action.tool}</Typography.Text></>}
                description={`${action.summary} - nobody approved it in time: nothing was changed.`}
            />
        )
    }

    return (
        <div
            role="group"
            aria-label={`Approval needed: ${action.summary}`}
            data-testid="ai-chat-action"
            style={{
                border: `1px solid ${token.colorWarningBorder}`,
                background: token.colorWarningBg,
                borderRadius: 8,
                padding: '10px 12px',
            }}
        >
            <Space size={6} style={{fontWeight: 600}}>
                <FaExclamationTriangle aria-hidden={true} style={{color: token.colorWarning}}/>
                <span>Approval needed · <Typography.Text code>{action.tool}</Typography.Text></span>
            </Space>
            <div data-testid="ai-chat-action-summary" style={{marginTop: 4}}>{action.summary}</div>
            <ActionArguments action={action}/>
            {
                decision.error &&
                <Alert type="error" showIcon={true} title={decision.error} data-testid="ai-chat-action-error" style={{marginBottom: 8}}/>
            }
            {
                pending
                    ? <div style={{display: 'flex', gap: 8, alignItems: 'center'}}>
                        <Button
                            type="primary"
                            size="small"
                            icon={<FaCheck aria-hidden={true}/>}
                            loading={decision.loading}
                            onClick={() => decision.approve(action.id)}
                            data-testid="ai-chat-action-approve"
                            aria-label={`Approve: ${action.summary}`}
                        >
                            Approve
                        </Button>
                        <Button
                            size="small"
                            icon={<FaTimes aria-hidden={true}/>}
                            loading={decision.loading}
                            onClick={() => decision.reject(action.id)}
                            data-testid="ai-chat-action-decline"
                            aria-label={`Decline: ${action.summary}`}
                        >
                            Decline
                        </Button>
                        <Typography.Text type="secondary" style={{marginLeft: 'auto', fontSize: '0.85em'}} data-testid="ai-chat-action-expires">
                            expires {expiresIn(action.expiresAt, now)}
                        </Typography.Text>
                    </div>
                    : <Typography.Text type="secondary">Decided - waiting for its outcome…</Typography.Text>
            }
        </div>
    )
}

/**
 * What became of a change of the AI chat (#2311): approved and made, approved but failed, declined -
 * or, in auto mode, made at once.
 *
 * @param item Item `outcome` of `chatItems`
 */
export function ChatActionOutcome({item}) {
    const {token} = theme.useToken()
    const action = item.action
    if (!action) {
        return (
            <Typography.Text type="secondary" data-testid="ai-chat-action-gone">
                This change is no longer recorded.
            </Typography.Text>
        )
    }
    const box = (tone, testId, content) => (
        <div
            data-testid={testId}
            style={{
                border: `1px solid ${tone.border}`,
                background: tone.background,
                borderRadius: 8,
                padding: '8px 12px',
                fontSize: '0.9em',
            }}
        >
            {content}
        </div>
    )
    const success = {border: token.colorSuccessBorder, background: token.colorSuccessBg}
    const failure = {border: token.colorErrorBorder, background: token.colorErrorBg}
    const neutral = {border: token.colorBorderSecondary, background: token.colorFillQuaternary}
    const by = item.auto ? "Done" : "Approved by you"
    switch (action.status) {
        case 'EXECUTED':
            return box(success, "ai-chat-action-executed",
                <><FaCheck aria-hidden={true} style={{color: token.colorSuccess}}/> {by} - {action.summary}.</>
            )
        case 'FAILED':
            return box(failure, "ai-chat-action-failed",
                <><FaTimes aria-hidden={true} style={{color: token.colorError}}/> {item.auto ? "Failed" : "Approved by you, but it failed"} - {action.summary}: {action.error}</>
            )
        case 'REJECTED':
            return box(neutral, "ai-chat-action-declined",
                <><FaTimes aria-hidden={true}/> Declined by you - {action.summary}. Nothing was changed.</>
            )
        default:
            return box(neutral, "ai-chat-action-running", <>{action.summary} - {action.status.toLowerCase()}</>)
    }
}
