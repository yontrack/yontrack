import {Space, Tag, Typography} from "antd";
import dayjs from "dayjs";
import utc from "dayjs/plugin/utc";
import TimestampText from "@components/common/TimestampText";
import {buildKnownName} from "@components/common/Titles";
import {
    EXPECTATION_DISPLAY,
    expectationReasonText,
    isScheduledOnLatestBuild,
    LIMIT_MIN_BUILDS,
    minutesText,
} from "@components/branches/validationExpectations";

/**
 * State section of the hover card of a validation cell (#2283, #2284): why the build is expected to get the
 * validation, how long it has been waiting and the limit after which it is stuck - or, for a validation
 * which only runs on a schedule, on the latest build of the branch, when its run is expected, and how to
 * trigger it by hand. An expected validation which ran on a newer build is superseded (#2294).
 *
 * @param expectation Expectation of the validation for the build (`Build.validationExpectations`), if any
 * @param validationStamp Validation stamp of the cell, with its `validationSchedule` when loaded
 */
export function StateSection({expectation, validationStamp}) {
    if (!expectation) return null
    const display = EXPECTATION_DISPLAY[expectation.state]
    // Superseded is also the state of an expected validation which ran on a newer build (#2294)
    const supersededByNewerRun = expectation.state === 'SUPERSEDED' && !isScheduledOnLatestBuild(validationStamp)
    const scheduled = expectation.state === 'SCHEDULED' ||
        (expectation.state === 'SUPERSEDED' && !supersededByNewerRun) ||
        expectation.stuckReason === 'SCHEDULED_RUN_MISSED'
    const reason = expectationReasonText(expectation)
    return (
        <Space orientation="vertical" size={2} style={{width: '100%'}} data-testid="validation-run-cell-card-state">
            <Space size={8}>
                <Tag color={display.color}>{display.label}</Tag>
                {reason && <Typography.Text type="secondary">{reason}</Typography.Text>}
            </Space>
            {
                supersededByNewerRun ?
                    <SupersededState expectation={expectation} validationStamp={validationStamp}/> :
                scheduled ?
                    <ScheduledState expectation={expectation} validationStamp={validationStamp}/> :
                    expectation.missedScheduledRuns !== null && expectation.missedScheduledRuns !== undefined ?
                        <>
                            <Typography.Text>
                                {expectation.missedScheduledRuns} missed scheduled run{expectation.missedScheduledRuns === 1 ? '' : 's'} since the last one
                            </Typography.Text>
                            {
                                expectation.nextExpectedRun &&
                                <Typography.Text type="secondary">
                                    <TimestampText prefix="Next expected run" value={expectation.nextExpectedRun}/>
                                </Typography.Text>
                            }
                        </> :
                        <ElapsedState expectation={expectation}/>
            }
        </Space>
    )
}

/**
 * An expected validation which did not run on the build, and ran on a newer build (#2294).
 */
function SupersededState({expectation, validationStamp}) {
    return (
        <Typography.Text data-testid="validation-run-cell-card-state-superseded">
            Not run on this build: {validationStamp?.name ?? 'the validation'} ran on a newer build
            {expectation.supersededByBuildName && <>, {expectation.supersededByBuildName}</>}
        </Typography.Text>
    )
}

/**
 * Text of the limit of a validation: the timeout set on its stamp (#2292), the limit learned from its history,
 * or none yet.
 */
const limitText = expectation => {
    if (expectation.limitMinutes === null || expectation.limitMinutes === undefined) {
        return `No limit yet (fewer than ${LIMIT_MIN_BUILDS} builds)`
    } else if (expectation.limitFrom === 'TIMEOUT') {
        return `Limit ${minutesText(expectation.limitMinutes)}, the timeout set on the validation stamp`
    } else {
        return `Limit ${minutesText(expectation.limitMinutes)}, learned from ${expectation.limitBuilds} ${expectation.limitFrom === 'START' ? 'started ' : ''}builds`
    }
}

/**
 * How long a validation has been running or waiting, and its limit - timed from its start when its pipeline
 * reported one and the limit is learned from the starts or is the timeout of the stamp (#2292), or for a
 * re-run (#2291).
 */
function ElapsedState({expectation}) {
    const started = !!expectation.startedAt
    const fromStart = started && (expectation.limitFrom === 'START' || expectation.limitFrom === 'TIMEOUT' || expectation.rerun)
    // A started validation which is stuck is no longer said to be running: it has had no result for that long
    const verb = !started ? 'Waiting' : expectation.state === 'STUCK' ? 'No result' : 'Running'
    return (
        <>
            {
                started &&
                <Typography.Text data-testid="validation-run-cell-card-state-started">
                    <TimestampText prefix={expectation.rerun ? 'Re-running since' : 'Started at'} value={expectation.startedAt}/>
                </Typography.Text>
            }
            <Typography.Text>
                {verb} for {minutesText(expectation.elapsedMinutes)}, since {fromStart ? 'its start' : 'the creation of the build'}
            </Typography.Text>
            <Typography.Text type="secondary" data-testid="validation-run-cell-card-state-limit">
                {limitText(expectation)}
            </Typography.Text>
            {
                expectation.startUrl &&
                <Typography.Link href={expectation.startUrl} target="_blank" rel="noreferrer">
                    Open the pipeline run
                </Typography.Link>
            }
        </>
    )
}

dayjs.extend(utc)

/**
 * Minutes from a time (in UTC, as the API gives it) to now, rounded down
 */
const minutesSince = time => Math.max(0, dayjs().diff(dayjs.utc(time), 'minute'))

/**
 * The state of a validation which only runs on a schedule, on the latest build of the branch (#2284).
 */
function ScheduledState({expectation, validationStamp}) {
    const schedule = validationStamp?.validationSchedule
    return (
        <>
            {
                expectation.state === 'SUPERSEDED' &&
                <Typography.Text data-testid="validation-run-cell-card-state-superseded">
                    Not run: the scheduled run went to a newer build
                    {expectation.supersededByBuildName && <> ({expectation.supersededByBuildName})</>}
                </Typography.Text>
            }
            {
                expectation.state === 'SCHEDULED' && <>
                    <Typography.Text>
                        Runs on a schedule on the latest build of the branch{schedule?.description ? ` (${schedule.description})` : ''}.
                    </Typography.Text>
                    {
                        expectation.scheduledRun &&
                        <Typography.Text data-testid="validation-run-cell-card-state-next-run">
                            {/* Once started, the run the build waits for is in the past: it is still reporting */}
                            <TimestampText
                                prefix={dayjs.utc(expectation.scheduledRun).isAfter(dayjs()) ? 'Next run starts at' : 'The scheduled run started at'}
                                value={expectation.scheduledRun}
                            />
                            {
                                expectation.typicalDurationMinutes !== null && expectation.typicalDurationMinutes !== undefined &&
                                <>, usually reports {minutesText(expectation.typicalDurationMinutes)} later</>
                            }
                        </Typography.Text>
                    }
                </>
            }
            {
                expectation.state === 'STUCK' && expectation.scheduledRun &&
                <Typography.Text data-testid="validation-run-cell-card-state-late">
                    <TimestampText prefix="The scheduled run of" value={expectation.scheduledRun}/> has not reported
                    {
                        expectation.limitMinutes !== null && expectation.limitMinutes !== undefined && <>
                            , {minutesText(Math.max(0, minutesSince(expectation.scheduledRun) - expectation.limitMinutes))} over
                            the limit (limit {minutesText(expectation.limitMinutes)}{expectation.limitFrom === 'TIMEOUT' ? ', the timeout set on the validation stamp' : ''})
                        </>
                    }
                </Typography.Text>
            }
            <ManualTrigger schedule={schedule}/>
            {
                expectation.state === 'SCHEDULED' && expectation.lastRun &&
                <Typography.Text type="secondary" data-testid="validation-run-cell-card-state-last-run">
                    <TimestampText prefix="Last run" value={expectation.lastRun.creation?.time}/>
                    {' '}on {buildKnownName(expectation.lastRun.build)} · {expectation.lastRun.lastStatus?.statusID?.name}
                </Typography.Text>
            }
        </>
    )
}

/**
 * How to trigger the validation by hand (#2284): a link to its job and/or a command, nothing when the
 * validation schedule has neither.
 *
 * @param schedule `ValidationStamp.validationSchedule`, if any
 */
export function ManualTrigger({schedule}) {
    if (!schedule?.triggerUrl && !schedule?.triggerText) return null
    return (
        <Space orientation="vertical" size={2} data-testid="validation-manual-trigger">
            <Typography.Text type="secondary">Needed earlier? Trigger it by hand:</Typography.Text>
            {
                schedule.triggerText &&
                <Typography.Text code copyable>{schedule.triggerText}</Typography.Text>
            }
            {
                schedule.triggerUrl &&
                <Typography.Link href={schedule.triggerUrl} target="_blank" rel="noreferrer">
                    Open the job
                </Typography.Link>
            }
        </Space>
    )
}
