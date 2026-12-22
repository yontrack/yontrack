import {useCallback, useState} from "react";
import {useEscapeToClose} from "@components/common/useEscapeToClose";
import {Popover, Space, theme, Typography} from "antd";
import Link from "next/link";
import {FaArrowRight} from "react-icons/fa";
import ValidationStampImage from "@components/validationStamps/ValidationStampImage";
import ValidationRunStatus from "@components/validationRuns/ValidationRunStatus";
import AnnotatedDescription from "@components/common/AnnotatedDescription";
import TimestampText from "@components/common/TimestampText";
import Duration from "@components/common/Duration";
import ActorBadge from "@components/common/actors/ActorBadge";
import {buildKnownName} from "@components/common/Titles";
import {validationRunUri} from "@components/common/Links";
import {useLoadedPopover} from "@components/common/useLoadedPopover";
import {HistorySection, useValidationRunCellHistory} from "@components/branches/ValidationRunCellHistory";
import {
    RunDataSection,
    runDataFindingsCount,
    useValidationRunCellRunData,
} from "@components/branches/ValidationRunCellRunData";
import {findingsCountText} from "@components/extension/findings/findingsModel";
import {StateSection} from "@components/branches/ValidationRunCellState";

/**
 * Header: the stamp and its description, the status of the latest run, the build and the time of
 * that status.
 */
function HeaderSection({build, validationStamp, run}) {
    return (
        <Space orientation="vertical" size={4} style={{width: '100%'}} data-testid="validation-run-cell-card-header">
            <Space size={8}>
                <ValidationStampImage validationStamp={validationStamp} size={24}/>
                <Typography.Text strong>{validationStamp.name}</Typography.Text>
            </Space>
            {
                (validationStamp.description || validationStamp.annotatedDescription) &&
                <Typography.Text type="secondary">
                    <AnnotatedDescription entity={validationStamp} disabled={false}/>
                </Typography.Text>
            }
            <Space size={8} wrap>
                <ValidationRunStatus status={run.lastStatus} tooltip={false}/>
                <Typography.Text type="secondary">
                    {buildKnownName(build)}
                    {' · '}
                    <TimestampText value={run.lastStatus.creation.time} relative={true}/>
                </Typography.Text>
            </Space>
        </Space>
    )
}

/**
 * Run: the description of the latest status, who set it and when, and the run time.
 */
function RunSection({run}) {
    return (
        <Space orientation="vertical" size={0} style={{width: '100%'}} data-testid="validation-run-cell-card-run">
            {
                (run.lastStatus.description || run.lastStatus.annotatedDescription) &&
                <AnnotatedDescription entity={run.lastStatus} disabled={false}/>
            }
            <Typography.Text type="secondary" italic style={{fontSize: '75%'}}>
                <TimestampText prefix="Created on" value={run.lastStatus.creation.time}/>
                {' '}
                <ActorBadge signature={run.lastStatus.creation} prefix="by"/>
            </Typography.Text>
            {
                Boolean(run.runInfo?.runTime) &&
                <Typography.Text>
                    Ran in <Duration
                    seconds={run.runInfo.runTime}
                    displaySeconds={true}
                    displaySecondsInTooltip={false}
                />
                </Typography.Text>
            }
        </Space>
    )
}

/**
 * Footer: the hint that a click on the cell changes the status, and the link to the run - to its
 * findings for a security scan (#2279), listed on the run page.
 */
function FooterSection({run, runData}) {
    const {token} = theme.useToken()
    const findings = runDataFindingsCount(runData)
    return (
        <div
            data-testid="validation-run-cell-card-footer"
            style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                gap: 8,
                borderTop: `1px solid ${token.colorBorderSecondary}`,
                paddingTop: 8,
            }}
        >
            <Typography.Text type="secondary" style={{fontSize: '85%'}}>Click to change the status</Typography.Text>
            <Link href={validationRunUri(run)} style={{display: 'inline-flex', alignItems: 'center', gap: 4}}>
                {findings !== null ? `View ${findingsCountText(findings)}` : 'Run details'}
                {' '}<FaArrowRight aria-hidden="true" focusable="false"/>
            </Link>
        </div>
    )
}

/**
 * The sections of the card, in their order of display. Each one returns `null` when it has
 * nothing to show, and is then not drawn: Header, State (#2283, and #2284 to come), Run, Run data,
 * History, Footer.
 */
const SECTIONS = [
    HeaderSection,
    StateSection,
    RunSection,
    RunDataSection,
    HistorySection,
    FooterSection,
]

/**
 * The hover card of a validation cell in the branch builds view (#2277): one card for every cell,
 * one fixed width whatever the stamp, built from sections.
 *
 * It opens on the hover and on the focus of `children`, and steps aside while `hidden` - while
 * the quick transition opened by a click on the cell is open. It stays open when the pointer
 * moves into it, so that its links can be clicked. Escape dismisses it. Its links are for the pointer:
 * from the keyboard, the quick transition opened by Enter offers the same navigation ("Open run").
 *
 * A section which needs more data than the branch page loads gets it from a query run here,
 * conditioned on `popover.requested`, and the card is shown once all of them have finished
 * (#2190): the Run data (#2279) and History (#2278) sections.
 *
 * @param build Build of the cell
 * @param validationStamp Validation stamp of the cell
 * @param run Latest run of the stamp for the build
 * @param runStatusCounts Counts of the runs of the build for the stamp, per last status, if loaded
 * @param expectation Expectation of the validation for the build (#2283), if any
 * @param onAllRuns Opens the list of all the runs of the build for the stamp
 * @param hidden Whether the card must stay closed
 * @param children Trigger of the card
 */
export default function ValidationRunCellCard({build, validationStamp, run, runStatusCounts, expectation, onAllRuns, hidden, children}) {
    const popover = useLoadedPopover()
    const {history, finished: historyLoaded} = useValidationRunCellHistory({
        build,
        validationStamp,
        run,
        condition: popover.requested,
    })
    const {runData, finished: runDataLoaded} = useValidationRunCellRunData({
        run,
        condition: popover.requested,
    })
    const loaded = historyLoaded && runDataLoaded
    const popoverProps = popover.props(loaded)

    const [open, setOpen] = useState(false)
    const closeCard = useCallback(() => setOpen(false), [])

    // The card closes when the quick transition opens, and stays closed after it: until the
    // trigger is hovered or focused again. Adjusted during the render, not in an effect.
    const [wasHidden, setWasHidden] = useState(hidden)
    if (hidden !== wasHidden) {
        setWasHidden(hidden)
        if (hidden) setOpen(false)
    }

    // Escape dismisses the card wherever the focus is: a card opened by the pointer too (WCAG 1.4.13)
    const shown = open && !hidden
    useEscapeToClose(shown, closeCard)

    // The card is drawn above a dialog: it closes before opening the list of all the runs
    const openAllRuns = () => {
        setOpen(false)
        onAllRuns?.()
    }

    const onOpenChange = (value) => {
        popoverProps.onOpenChange(value)
        // While hidden, antd still reports the pointer entering - but not it leaving, the card
        // being closed for it: ignoring both
        if (!hidden) setOpen(value)
    }

    return (
        <Popover
            styles={popoverProps.styles}
            trigger={['hover', 'focus']}
            placement="bottom"
            open={shown}
            onOpenChange={onOpenChange}
            content={
                <div
                    data-testid={`validation-run-cell-card-${run.id}`}
                    style={{width: 360, maxHeight: '60vh', overflowY: 'auto'}}
                >
                    <Space orientation="vertical" size={12} style={{width: '100%'}}>
                        {SECTIONS.map((Section, index) =>
                            <Section
                                key={index}
                                build={build}
                                validationStamp={validationStamp}
                                run={run}
                                runStatusCounts={runStatusCounts}
                                expectation={expectation}
                                history={history}
                                runData={runData}
                                onAllRuns={openAllRuns}
                            />
                        )}
                    </Space>
                </div>
            }
        >
            <span style={{display: 'inline-block'}}>
                {children}
            </span>
        </Popover>
    )
}
