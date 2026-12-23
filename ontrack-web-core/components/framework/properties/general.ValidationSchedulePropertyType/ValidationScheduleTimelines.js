import {theme} from "antd";

/**
 * Small timelines showing which build each run of a validation schedule validates (#2296), one for each
 * value of `runsOn`, coloured from the antd theme so that they follow the light and dark modes.
 *
 * The user documentation carries the same drawings as static images, in
 * `ontrack-docs/docs/content/configuration/validation-schedule-*.svg`: keep both in step.
 */

const WIDTH = 380
const HEIGHT = 150
const LANE_START = 38
const LANE_GAP = 24
const FIRST_LANE = 30

const laneY = index => FIRST_LANE + index * LANE_GAP

const useColors = () => {
    const {token} = theme.useToken()
    return {
        text: token.colorText,
        muted: token.colorTextSecondary,
        border: token.colorBorder,
        success: token.colorSuccess,
        warning: token.colorWarning,
        schedule: token.geekblue6 ?? token.colorPrimary,
    }
}

function Timeline({label, children}) {
    return (
        <svg
            viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
            role="img"
            aria-label={label}
            style={{width: '100%', height: 'auto', display: 'block', fontSize: 11, fontFamily: 'inherit'}}
        >
            {children}
        </svg>
    )
}

function Lanes({builds, colors}) {
    return builds.map((build, index) => (
        <g key={build}>
            <text x={0} y={laneY(index) + 4} fill={colors.muted}>{build}</text>
            <line x1={LANE_START} y1={laneY(index)} x2={WIDTH - 4} y2={laneY(index)}
                  stroke={colors.border} strokeDasharray="2 3"/>
        </g>
    ))
}

function BuildCreated({x, lane, colors}) {
    const y = laneY(lane)
    return <rect x={x - 4.5} y={y - 4.5} width={9} height={9} transform={`rotate(45 ${x} ${y})`} fill={colors.text}/>
}

function Marker({x, label, colors}) {
    return <>
        <line x1={x} y1={18} x2={x} y2={laneY(3) + 8} stroke={colors.schedule} strokeDasharray="4 3"/>
        <text x={x} y={12} textAnchor="middle" fill={colors.schedule}>{label}</text>
    </>
}

const range = (from, to, step) => {
    const values = []
    for (let x = from; x < to; x += step) values.push(x)
    return values
}

/**
 * `SAME_BUILD`: a soak test every 15 minutes runs on #121, the build on the canary, then on #124 once
 * promoted there. Yontrack follows the build receiving the runs.
 */
export function BuildUnderTestTimeline() {
    const colors = useColors()
    const promotion = 210
    return (
        <Timeline
            label="The build under test: the soak test runs every 15 minutes on build 121, the build on the canary. Once build 124 is promoted to the canary, the runs move to 124 and Yontrack follows it: 121 is no longer tracked, and 122 and 123 never get the soak test."
        >
            <text x={LANE_START} y={12} fill={colors.muted}>10:00</text>
            <text x={WIDTH - 4} y={12} textAnchor="end" fill={colors.muted}>14:00</text>
            <Marker x={promotion} label="#124 → canary" colors={colors}/>
            <Lanes builds={['#121', '#122', '#123', '#124']} colors={colors}/>
            <BuildCreated x={48} lane={0} colors={colors}/>
            <BuildCreated x={100} lane={1} colors={colors}/>
            <BuildCreated x={150} lane={2} colors={colors}/>
            <BuildCreated x={190} lane={3} colors={colors}/>
            {range(66, promotion - 4, 20).map((x, index) =>
                <circle key={x} cx={x} cy={laneY(0)} r={4.5} fill={index === 4 ? colors.warning : colors.success}/>
            )}
            <text x={promotion + 8} y={laneY(0) + 4} fill={colors.muted}>no longer tracked</text>
            {range(promotion + 16, WIDTH - 4, 20).map(x =>
                <circle key={x} cx={x} cy={laneY(3)} r={4.5} fill={colors.success}/>
            )}
            <text x={0} y={128} fill={colors.text}>◆ build created <tspan fill={colors.success}>●</tspan> run of the soak test, every 15 min</text>
            <text x={0} y={144} fill={colors.muted}>The runs move to the new canary build: Yontrack follows them.</text>
        </Timeline>
    )
}

/**
 * `LATEST_BUILD`: a nightly job at 02:00 validates #122, the latest build at that time. #120 and #121 are
 * superseded, #123 is scheduled for the next night.
 */
export function LatestBuildTimeline() {
    const colors = useColors()
    const tuesday = 220
    const wednesday = 350
    return (
        <Timeline
            label="The latest build of the branch: the nightly run at 02:00 validates build 122, the latest at that time. Builds 120 and 121 are superseded, and build 123 is scheduled for the next night."
        >
            <Marker x={tuesday} label="Tue 02:00" colors={colors}/>
            <Marker x={wednesday} label="Wed 02:00" colors={colors}/>
            <Lanes builds={['#120', '#121', '#122', '#123']} colors={colors}/>
            <BuildCreated x={50} lane={0} colors={colors}/>
            <BuildCreated x={110} lane={1} colors={colors}/>
            <BuildCreated x={170} lane={2} colors={colors}/>
            <BuildCreated x={260} lane={3} colors={colors}/>
            <text x={60} y={laneY(0) + 4} fill={colors.muted}>superseded</text>
            <text x={120} y={laneY(1) + 4} fill={colors.muted}>superseded</text>
            <circle cx={tuesday} cy={laneY(2)} r={5.5} fill={colors.success}/>
            <circle cx={wednesday} cy={laneY(3)} r={5.5} fill="none" stroke={colors.schedule} strokeWidth={1.5}
                    strokeDasharray="3 2"/>
            <text x={270} y={laneY(3) + 4} fill={colors.schedule}>scheduled</text>
            <text x={0} y={128} fill={colors.text}>◆ build created <tspan fill={colors.success}>●</tspan> nightly run <tspan fill={colors.schedule}>◌</tspan> next run</text>
            <text x={0} y={144} fill={colors.muted}>Each night validates the latest build; the others are superseded.</text>
        </Timeline>
    )
}
