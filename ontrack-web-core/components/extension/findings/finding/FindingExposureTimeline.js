import {Fragment} from "react";
import Link from "next/link";
import {Space, theme, Tooltip, Typography} from "antd";
import {branchUri} from "@components/common/Links";
import TimestampText from "@components/common/TimestampText";
import PeriodBuild, {UNKNOWN_BUILD} from "@components/extension/findings/finding/PeriodBuild";
import {
    boundaryBarText,
    boundaryBuildName,
    boundaryFilterShortName,
    boundaryLabel,
    boundaryStepName,
    exposureTimeline,
    formatExposureDuration,
    OUTSIDE_BRANCH_MODEL_TITLE,
} from "@components/extension/findings/findingsModel";

const LANE_HEIGHT = 44
const BAR_TOP = 24
const BAR_HEIGHT = 10
const LABEL_WIDTH = 200
/** Below this room, in % of the axis, the label of a period is not drawn: its tooltip and the table carry it. */
const LABEL_MIN_ROOM = 3.5
/** Space kept, in pixels, between the label of a period and the bar of the next one. */
const LABEL_GAP = 6

/**
 * The second line of the name of a lane: its stamp, when its branch has several, and the component
 * of its latest scan, when tagged — "trivy-image · component frontend".
 */
const laneDetails = (lane) =>
    [lane.showStamp ? lane.validationStamp.name : null, lane.component ? `component ${lane.component}` : null]
        .filter(Boolean)
        .join(' · ')

/** Shortest a build of a label gets, in pixels: a couple of characters and an ellipsis. */
const LABEL_BUILD_MIN_WIDTH = 24
/** Opacity of the bars of a branch outside the branch model: still read, but greyed. Its name keeps a readable contrast. */
const NOT_COUNTING_OPACITY = 0.5

/** A tick closer than this to an end of the axis, in %, is aligned on that end rather than centred. */
const TICK_EDGE = 3

/**
 * One line, cut with an ellipsis. Not antd's `ellipsis`: the parts of the label of a period each
 * need their own, and to shrink in a given order.
 */
const ellipsis = {overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap'}

function periodLabel(bar, shortName) {
    const {period} = bar
    const from = period.startedInBuild ?? UNKNOWN_BUILD
    const duration = formatExposureDuration(period.durationSeconds, period.ongoing)
    const accepted = period.acceptedSpans?.length > 0 ? ', accepted' : ''
    if (period.ongoing) {
        return `Exposed since ${from}${accepted}, ${duration}`
    } else {
        const raw = `Exposed from ${from}, fixed in ${period.endedInBuild ?? UNKNOWN_BUILD}${accepted}, ${duration}`
        return bar.boundary ? `${raw}. ${boundaryLabel(bar.boundary, shortName, bar.nextPeriod)}` : raw
    }
}

function RunText({run}) {
    return run ? <> (run #{run.runOrder})</> : null
}

function PeriodTooltip({bar, shortName}) {
    const {period} = bar
    return (
        <Space orientation="vertical" size={0}>
            <span>From <b>{period.startedInBuild ?? UNKNOWN_BUILD}</b><RunText run={period.startedBy}/>, <TimestampText
                value={period.startedAt}/></span>
            {
                period.endedAt ?
                    <span>Fixed in <b>{period.endedInBuild ?? UNKNOWN_BUILD}</b><RunText run={period.endedBy}/>, <TimestampText
                        value={period.endedAt}/></span> :
                    <span>Still exposed</span>
            }
            {
                period.acceptedSpans?.map((acceptedSpan, index) =>
                    <span key={index}>
                        Accepted from <TimestampText value={acceptedSpan.from}/>
                        {acceptedSpan.acceptance?.expiresAt ? `, until ${acceptedSpan.acceptance.expiresAt}` : ''}
                    </span>
                )
            }
            <span>{formatExposureDuration(period.durationSeconds, period.ongoing)}</span>
            {
                bar.boundary &&
                <span>{boundaryLabel(bar.boundary, shortName, bar.nextPeriod)}</span>
            }
        </Space>
    )
}

/** A build of the label of a period: shrinks down to a few characters, with an ellipsis. */
function LabelBuild({run, name}) {
    return (
        <span style={{flex: '0 1 auto', minWidth: LABEL_BUILD_MIN_WIDTH, ...ellipsis}}>
            <PeriodBuild run={run} name={name}/>
        </span>
    )
}

/** A part of the label of a period which never shrinks, its spaces kept for the text to read as it shows. */
const Unshrunk = ({children}) => <span style={{flex: 'none', whiteSpace: 'pre'}}>{children}</span>

const Arrow = () => <Unshrunk> → </Unshrunk>

/**
 * The label above the bar of a period: its builds, then its status. It never goes beyond the room
 * of its period, up to the next period of the lane or to the end of the axis: the status is cut
 * first (it shrinks a thousand times faster), then the builds, each with an ellipsis. The full text
 * is in its native tooltip, as in the `aria-label` of the bar.
 */
function BarLabel({bar, shortName}) {
    return (
        <Typography.Text
            type="secondary"
            data-testid="finding-exposure-label"
            title={periodLabel(bar, shortName)}
            style={{
                position: 'absolute',
                top: 0,
                left: `${bar.left}%`,
                maxWidth: `calc(${bar.labelRoom}% - ${LABEL_GAP}px)`,
                display: 'flex',
                alignItems: 'center',
                fontSize: 12,
                ...ellipsis,
            }}
        >
            <LabelBuild run={bar.period.startedBy} name={bar.period.startedInBuild}/>
            {
                bar.fixed &&
                <><Arrow/><LabelBuild run={bar.period.endedBy} name={bar.period.endedInBuild}/></>
            }
            {
                bar.boundary?.status === 'MATCHED' && !bar.onFixingBuild &&
                <>
                    <Arrow/>
                    <Unshrunk>{boundaryStepName(shortName)} in </Unshrunk>
                    <LabelBuild run={{build: bar.boundary.build}} name={boundaryBuildName(bar.boundary)}/>
                </>
            }
            <span style={{flex: '0 1000 auto', minWidth: 0, ...ellipsis, whiteSpace: 'pre'}}>
                {bar.accepted.length > 0 && ' · accepted'}
                {' · '}
                {
                    bar.boundary ?
                        boundaryBarText(bar.period, bar.boundary, shortName) :
                        formatExposureDuration(bar.period.durationSeconds, bar.period.ongoing)
                }
            </span>
        </Typography.Text>
    )
}

/** A green dot: solid for a fix which counts, hollow for a fix which only the scan has seen. */
const fixDotStyle = (token, solid) => solid ? {
    background: token.colorSuccess,
    border: `2px solid ${token.colorBgContainer}`,
} : {
    background: token.colorBgContainer,
    border: `3px solid ${token.colorSuccess}`,
}

/** The hatched stretch: the finding is fixed, in a build which does not count yet. */
const hatching = (token) => ({
    boxSizing: 'border-box',
    borderTop: `1px solid ${token.colorError}`,
    borderBottom: `1px solid ${token.colorError}`,
    background: `repeating-linear-gradient(135deg, ${token.colorError} 0 3px, transparent 3px 6px)`,
})

/**
 * The exposure of a finding on a time axis, one lane per branch and stamp: a bar per period, red
 * while exposed, amber while accepted — still counting as exposed — and ending on a green dot when
 * fixed, with the builds at its ends. The table below carries the same data, as text.
 *
 * Read against a filter, a period which ended is red until its scan fix, on a hollow dot, then hatched
 * until a matching build, on a solid dot: a solid dot then only ever means a fix in a matching build.
 *
 * The lanes of the branches outside the branch model of the project come last, greyed, under a line
 * saying that they do not count toward the state of the finding.
 *
 * @param exposures The exposures of the finding, with the boundaries of their periods under a filter
 * @param filter The filter they have been read against, if any
 * @param now End of the axis
 */
export default function FindingExposureTimeline({exposures, filter, now = new Date()}) {

    const {token} = theme.useToken()
    const timeline = exposureTimeline(exposures, now, {filtered: !!filter})
    if (!timeline) return null
    const shortName = boundaryFilterShortName(filter)

    const dot = (left, solid, testId) =>
        <div
            aria-hidden="true"
            data-testid={testId}
            style={{
                position: 'absolute',
                top: BAR_TOP - 3,
                left: `calc(${left}% - 8px)`,
                width: 16,
                height: 16,
                borderRadius: '50%',
                boxSizing: 'border-box',
                ...fixDotStyle(token, solid),
            }}
        />

    return (
        <div data-testid="finding-exposure-timeline" style={{overflowX: 'auto'}}>
            <div style={{minWidth: 640}}>
                {
                    timeline.lanes.map(lane =>
                        <Fragment key={lane.key}>
                        {
                            lane.firstNotCounting &&
                            <div
                                data-testid="finding-exposure-timeline-not-counting"
                                style={{
                                    marginTop: 8,
                                    paddingTop: 4,
                                    borderTop: `1px dashed ${token.colorBorderSecondary}`,
                                }}
                            >
                                <Typography.Text type="secondary" strong style={{fontSize: 12}}>
                                    {OUTSIDE_BRANCH_MODEL_TITLE}
                                </Typography.Text>
                            </div>
                        }
                        <div
                            data-testid={`finding-exposure-lane-${lane.branch.name}-${lane.validationStamp.name}`}
                            data-counts={lane.counts ? 'true' : 'false'}
                            style={{display: 'flex', alignItems: 'center', height: LANE_HEIGHT}}
                        >
                            <div
                                data-testid="finding-exposure-lane-name"
                                style={{width: LABEL_WIDTH, flexShrink: 0, minWidth: 0, paddingRight: 12, lineHeight: 1.3}}
                            >
                                <div style={ellipsis}>
                                    <Link href={branchUri(lane.branch)} title={lane.branch.name}
                                          style={lane.counts ? undefined : {color: token.colorTextSecondary}}>
                                        {lane.branch.name}
                                    </Link>
                                </div>
                                {
                                    (lane.showStamp || lane.component) &&
                                    <div style={ellipsis}>
                                        <Typography.Text type="secondary" style={{fontSize: 12}}
                                                         title={laneDetails(lane)}>
                                            {laneDetails(lane)}
                                        </Typography.Text>
                                    </div>
                                }
                            </div>
                            <div data-testid="finding-exposure-track"
                                 style={{
                                     position: 'relative',
                                     flex: 1,
                                     minWidth: 0,
                                     height: LANE_HEIGHT,
                                     opacity: lane.counts ? undefined : NOT_COUNTING_OPACITY,
                                 }}>
                                {
                                    lane.bars.map((bar, index) =>
                                        <div key={index}>
                                            <Tooltip title={<PeriodTooltip bar={bar} shortName={shortName}/>}>
                                                <div
                                                    role="img"
                                                    aria-label={periodLabel(bar, shortName)}
                                                    data-testid="finding-exposure-bar"
                                                    style={{
                                                        position: 'absolute',
                                                        top: BAR_TOP,
                                                        left: `${bar.left}%`,
                                                        width: `${bar.width}%`,
                                                        minWidth: 4,
                                                        height: BAR_HEIGHT,
                                                        borderRadius: 2,
                                                        background: token.colorError,
                                                        overflow: 'hidden',
                                                    }}
                                                >
                                                    {
                                                        bar.accepted.map((accepted, spanIndex) =>
                                                            <div
                                                                key={spanIndex}
                                                                data-testid="finding-exposure-accepted"
                                                                style={{
                                                                    position: 'absolute',
                                                                    top: 0,
                                                                    bottom: 0,
                                                                    left: `${bar.width > 0 ? ((accepted.left - bar.left) / bar.width) * 100 : 0}%`,
                                                                    width: `${bar.width > 0 ? (accepted.width / bar.width) * 100 : 100}%`,
                                                                    background: token.colorWarning,
                                                                }}
                                                            />
                                                        )
                                                    }
                                                </div>
                                            </Tooltip>
                                            {
                                                bar.wait &&
                                                <Tooltip title={<PeriodTooltip bar={bar} shortName={shortName}/>}>
                                                    <div
                                                        aria-hidden="true"
                                                        data-testid="finding-exposure-wait"
                                                        style={{
                                                            position: 'absolute',
                                                            top: BAR_TOP,
                                                            left: `${bar.wait.left}%`,
                                                            width: `${bar.wait.width}%`,
                                                            height: BAR_HEIGHT,
                                                            ...hatching(token),
                                                        }}
                                                    />
                                                </Tooltip>
                                            }
                                            {
                                                bar.fixDot === 'SOLID' &&
                                                dot(bar.left + bar.width, true, 'finding-exposure-fix')
                                            }
                                            {
                                                bar.fixDot === 'HOLLOW' &&
                                                dot(bar.left + bar.width, false, 'finding-exposure-scan-fix')
                                            }
                                            {
                                                bar.matchDot !== null &&
                                                dot(bar.matchDot, true, 'finding-exposure-fix')
                                            }
                                            {
                                                bar.labelRoom >= LABEL_MIN_ROOM &&
                                                <BarLabel bar={bar} shortName={shortName}/>
                                            }
                                        </div>
                                    )
                                }
                            </div>
                        </div>
                        </Fragment>
                    )
                }
                <div style={{display: 'flex'}}>
                    <div style={{width: LABEL_WIDTH, flexShrink: 0}}/>
                    <div style={{
                        position: 'relative',
                        flex: 1,
                        height: 20,
                        borderTop: `1px solid ${token.colorBorderSecondary}`,
                    }}>
                        {
                            timeline.ticks.map(tick =>
                                <Typography.Text
                                    key={tick.key}
                                    type="secondary"
                                    style={{
                                        position: 'absolute',
                                        top: 2,
                                        left: `${tick.left}%`,
                                        transform: tick.left < TICK_EDGE ? 'none' : (tick.left > 100 - TICK_EDGE ? 'translateX(-100%)' : 'translateX(-50%)'),
                                        fontSize: 11,
                                        whiteSpace: 'nowrap',
                                    }}
                                >
                                    {tick.label}
                                </Typography.Text>
                            )
                        }
                    </div>
                </div>
                <Space size={16} wrap style={{marginTop: 8, fontSize: 12}}>
                    <Space size={4}>
                        <span aria-hidden="true" style={{display: 'inline-block', width: 12, height: 8, borderRadius: 2, background: token.colorError}}/>
                        <Typography.Text type="secondary">Exposed</Typography.Text>
                    </Space>
                    <Space size={4}>
                        <span aria-hidden="true" style={{display: 'inline-block', width: 12, height: 8, borderRadius: 2, background: token.colorWarning}}/>
                        <Typography.Text type="secondary">Accepted (still counts as exposed)</Typography.Text>
                    </Space>
                    {
                        filter ?
                            <>
                                <Space size={4}>
                                    <span aria-hidden="true" style={{display: 'inline-block', width: 16, height: 8, ...hatching(token)}}/>
                                    <Typography.Text type="secondary">Fixed, not in a matching build</Typography.Text>
                                </Space>
                                <Space size={4}>
                                    <span aria-hidden="true" style={{display: 'inline-block', width: 10, height: 10, borderRadius: '50%', boxSizing: 'border-box', ...fixDotStyle(token, false), borderWidth: 2}}/>
                                    <Typography.Text type="secondary">Scan fix</Typography.Text>
                                </Space>
                                <Space size={4}>
                                    <span aria-hidden="true" style={{display: 'inline-block', width: 10, height: 10, borderRadius: '50%', background: token.colorSuccess}}/>
                                    <Typography.Text type="secondary">Fix in a matching build</Typography.Text>
                                </Space>
                            </> :
                            <Space size={4}>
                                <span aria-hidden="true" style={{display: 'inline-block', width: 10, height: 10, borderRadius: '50%', background: token.colorSuccess}}/>
                                <Typography.Text type="secondary">Fixed</Typography.Text>
                            </Space>
                    }
                </Space>
            </div>
        </div>
    )
}
