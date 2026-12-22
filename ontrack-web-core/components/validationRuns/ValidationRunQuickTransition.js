import {useRef, useState} from "react";
import {Alert, Button, Divider, Input, Popover, Radio, Space, Spin} from "antd";
import {gql} from "graphql-request";
import {callGraphQL, useQuery} from "@components/services/GraphQL";
import {useRefData} from "@components/providers/RefDataProvider";
import {isAuthorized} from "@components/common/authorizations";
import ValidationRunHistoryDialog, {
    useValidationRunHistoryDialog
} from "@components/validationRuns/ValidationRunHistoryDialog";
import Link from "next/link";
import {validationRunUri} from "@components/common/Links";
import {FaArrowLeft, FaArrowRight, FaCheck, FaComment, FaHistory, FaSyncAlt} from "react-icons/fa";
import ValidationRunStatusIcon from "@components/validationRuns/ValidationRunStatusIcon";
import {clickPopoverClassNames} from "@components/common/clickPopover";

const FIXED = 'FIXED'

/**
 * The next statuses offered for a run in `statusId`, FIXED first when it is one of them: it is
 * the change the popover exists for, and it should not move around from one status to the next.
 *
 * @param validationRunStatuses `refData.validationRunStatuses`
 * @param statusId Current status of the run
 */
export function quickTransitionStatuses(validationRunStatuses, statusId) {
    const next = validationRunStatuses.getAccessibleStatuses(statusId).filter(it => it)
    return [
        ...next.filter(it => it.id === FIXED),
        ...next.filter(it => it.id !== FIXED),
    ]
}

const RUN_QUERY = gql`
    query ValidationRunQuickTransition($id: Int!) {
        validationRuns(id: $id) {
            id
            lastStatus {
                statusID {
                    id
                    name
                }
            }
            authorizations {
                name
                action
                authorized
            }
        }
    }
`

const CHANGE_STATUS = gql`
    mutation QuickChangeValidationRunStatus(
        $runId: Int!,
        $statusId: String!,
        $description: String,
    ) {
        changeValidationRunStatus(input: {
            validationRunId: $runId,
            validationRunStatusId: $statusId,
            description: $description,
        }) {
            errors {
                message
            }
        }
    }
`

/**
 * Name of a status, after its mark. The mark is decorative: the name next to it already names
 * the button or the option it is in.
 */
function StatusLabel({status}) {
    return (
        <Space size={4}>
            <ValidationRunStatusIcon statusID={status} variant="inline" decorative/>
            {status.name}
        </Space>
    )
}

/**
 * Content of the popover. Mounted only while the popover is open, so that the run is loaded
 * when it opens and the popover acts on its *current* status, whatever the host loaded earlier.
 * Refresh loads it again, for a status changed elsewhere since.
 */
function QuickTransitionContent({run, onChanged, onRefresh, onHistory, onNavigate}) {

    const {validationRunStatuses} = useRefData()

    // Bumped by Refresh, to load the run again
    const [reloads, setReloads] = useState(0)

    const {data: currentRun, loading, error: loadingError} = useQuery(RUN_QUERY, {
        variables: {id: Number(run.id)},
        deps: [run.id, reloads],
        dataFn: data => data.validationRuns[0],
    })

    const [changing, setChanging] = useState(false)
    const [error, setError] = useState()
    const [withComment, setWithComment] = useState(false)
    const [commentStatusId, setCommentStatusId] = useState()
    const [comment, setComment] = useState('')

    const statuses = currentRun && isAuthorized(currentRun, 'validation_run', 'status_change') ?
        quickTransitionStatuses(validationRunStatuses, currentRun.lastStatus.statusID.id) :
        []

    const changeStatus = async (statusId, description) => {
        setChanging(true)
        setError(undefined)
        try {
            const data = await callGraphQL({
                query: CHANGE_STATUS,
                variables: {
                    runId: Number(run.id),
                    statusId,
                    description: description || null,
                },
            })
            // No payload at all when the session has expired and the user is being signed out
            const payload = data?.changeValidationRunStatus
            const errors = payload?.errors
            if (errors && errors.length > 0) {
                setError(errors[0].message)
            } else if (payload) {
                onChanged()
            }
        } catch (ex) {
            setError(ex.message)
        } finally {
            setChanging(false)
        }
    }

    const refresh = () => {
        setError(undefined)
        // The status picked before may not be a next status of the reloaded run
        setCommentStatusId(undefined)
        setReloads(reloads + 1)
        onRefresh()
    }

    // 'none' when the run cannot change status from here, then only its history and its page are offered
    const mode = statuses.length === 0 ? 'none' : (withComment ? 'comment' : 'quick')

    return (
        <Space
            data-testid={`validation-run-quick-transition-${run.id}`}
            orientation="vertical"
            style={{minWidth: '14em', maxWidth: '22em'}}
        >
            {loading && <Spin size="small"/>}
            {loadingError && <Alert type="error" showIcon title={loadingError}/>}
            {
                mode === 'quick' &&
                <Space wrap>
                    {
                        statuses.map((status, index) =>
                            <Button
                                key={status.id}
                                type={index === 0 ? 'primary' : 'default'}
                                size="small"
                                disabled={changing}
                                autoFocus={index === 0}
                                onClick={() => changeStatus(status.id)}
                            >
                                <StatusLabel status={status}/>
                            </Button>
                        )
                    }
                </Space>
            }
            {
                mode === 'comment' &&
                <Space orientation="vertical" style={{width: '100%'}}>
                    <Radio.Group
                        size="small"
                        optionType="button"
                        value={commentStatusId}
                        onChange={e => setCommentStatusId(e.target.value)}
                        options={statuses.map(status => ({label: <StatusLabel status={status}/>, value: status.id}))}
                    />
                    <Input.TextArea
                        aria-label="Comment"
                        placeholder="Comment"
                        autoSize={{minRows: 2, maxRows: 6}}
                        value={comment}
                        onChange={e => setComment(e.target.value)}
                    />
                    <Button
                        type="primary"
                        size="small"
                        icon={<FaCheck/>}
                        disabled={!commentStatusId || changing}
                        onClick={() => changeStatus(commentStatusId, comment)}
                    >
                        Confirm
                    </Button>
                </Space>
            }
            {error && <Alert type="error" showIcon title={error}/>}
            {(mode !== 'none' || loadingError) && <Divider style={{margin: 0}}/>}
            <Space wrap>
                {
                    mode === 'quick' &&
                    <Button size="small" type="text" icon={<FaComment/>} onClick={() => setWithComment(true)}>
                        With comment…
                    </Button>
                }
                {
                    mode === 'comment' &&
                    <Button size="small" type="text" icon={<FaArrowLeft/>} onClick={() => setWithComment(false)}>
                        Back
                    </Button>
                }
                <Button size="small" type="text" icon={<FaHistory/>} onClick={onHistory}>
                    History…
                </Button>
                {/*
                    A link, not a button: it navigates, and opens in a new tab like any other link.
                    `onNavigate` and not `onClick`, so that the popover stays open when the run
                    opens in another tab. Drawn like the small text buttons next to it: their
                    colour and their horizontal padding.
                */}
                <Link
                    href={validationRunUri(run)}
                    onNavigate={onNavigate}
                    style={{color: 'inherit', padding: '0 7px', display: 'inline-flex', alignItems: 'center', gap: 8}}
                >
                    <FaArrowRight aria-hidden="true" focusable="false"/>
                    Open run
                </Link>
                <Button size="small" type="text" icon={<FaSyncAlt/>} disabled={loading || changing} onClick={refresh}>
                    Refresh
                </Button>
            </Space>
        </Space>
    )
}

/**
 * Clicking `children` - the status of a validation run - opens a popover to move the run to one
 * of its next statuses in one click, to add a comment while doing so, to open its history, to go
 * to its page, or to load it again - the popover and its host - after a change made elsewhere.
 *
 * @param run Validation run, only its `id` is used
 * @param label Accessible name of the trigger, for when `children` alone does not say which run it is
 * @param onChange Called after the status of the run has changed, and when the popover closes after
 * a Refresh, so that the host loads the run again. Not on Refresh itself: a host may replace its
 * content with a skeleton while it reloads, which would take the open popover away with it.
 * @param children Trigger of the popover, or a function `({open}) => trigger`, so that the
 * trigger can silence its own hover popover while this one is open
 * @param wrapTrigger Optional `(trigger, {open}) => element`, to wrap the trigger - the focusable
 * element and this popover - in another popover, such as the hover card of a validation cell, which
 * then opens on the focus of the trigger as well as on its hover
 */
export default function ValidationRunQuickTransition({run, label, onChange, children, wrapTrigger}) {

    const [open, setOpen] = useState(false)
    const triggerRef = useRef()

    const historyDialog = useValidationRunHistoryDialog()

    // Set by Refresh: the host reloads the run once the popover closes
    const refreshed = useRef(false)

    const changeOpen = (value) => {
        setOpen(value)
        if (!value && refreshed.current) {
            refreshed.current = false
            if (onChange) onChange()
        }
    }

    const close = () => {
        changeOpen(false)
        triggerRef.current?.focus()
    }

    const onChanged = () => {
        // The change itself reloads the host, once
        refreshed.current = false
        close()
        if (onChange) onChange()
    }

    // The popover stays open, on the reloaded run
    const onRefresh = () => {
        refreshed.current = true
    }

    const onHistory = () => {
        // The host reloading now would take the history dialog away with it: it reloads when
        // the popover next closes, or on a change made from the dialog
        setOpen(false)
        triggerRef.current?.focus()
        historyDialog.start({id: run.id})
    }

    const trigger = (
        <Popover
            trigger="click"
            classNames={clickPopoverClassNames}
            placement="bottom"
            open={open}
            onOpenChange={changeOpen}
            destroyOnHidden={true}
            content={
                <div onKeyDown={e => {
                    if (e.key === 'Escape') close()
                }}>
                    <QuickTransitionContent
                        run={run}
                        onChanged={onChanged}
                        onRefresh={onRefresh}
                        onHistory={onHistory}
                        onNavigate={close}
                    />
                </div>
            }
        >
            <span
                ref={triggerRef}
                role="button"
                tabIndex={0}
                aria-label={label}
                aria-haspopup="dialog"
                aria-expanded={open}
                className="ot-action"
                style={{display: 'inline-block'}}
                onKeyDown={e => {
                    if (e.key === 'Enter' || e.key === ' ') {
                        e.preventDefault()
                        changeOpen(!open)
                    } else if (e.key === 'Escape') {
                        changeOpen(false)
                    }
                }}
            >
                {typeof children === 'function' ? children({open}) : children}
            </span>
        </Popover>
    )

    return (
        <>
            {wrapTrigger ? wrapTrigger(trigger, {open}) : trigger}
            <ValidationRunHistoryDialog dialog={historyDialog} onChange={onChange}/>
        </>
    )
}
