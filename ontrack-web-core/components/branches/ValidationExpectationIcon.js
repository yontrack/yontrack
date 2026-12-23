import {FaHourglassHalf, FaPlay, FaRegClock, FaShare} from "react-icons/fa";

/**
 * Glyph drawn inside the mark of each state, carrying its meaning without the colour (WCAG 1.4.1):
 * an hourglass when stuck, a clock when waiting for a scheduled run, a "passed on" arrow when the
 * scheduled runs went to a newer build (#2284). Running and waiting have none: the solid ring of the one and
 * the dashed circle of the other tell them apart (#2291).
 */
const GLYPHS = {
    STUCK: FaHourglassHalf,
    SCHEDULED: FaRegClock,
    SUPERSEDED: FaShare,
}

const CLASS_NAMES = {
    RUNNING: 'ot-validation-expectation-running',
    WAITING: 'ot-validation-expectation-waiting',
    STUCK: 'ot-validation-expectation-stuck',
    SCHEDULED: 'ot-validation-expectation-scheduled',
    SUPERSEDED: 'ot-validation-expectation-superseded',
}

/**
 * Mark of a validation which a build is expected to get and which has not reported, the size of a status
 * icon in the branch builds view (~22px).
 *
 * Running (#2291), reported as started by its pipeline: a blue ring with a turning arc, still when the user
 * prefers reduced motion. Waiting, expected and not started: a static dashed blue circle. Stuck, an amber
 * ring with an hourglass. For a validation which only runs on a
 * schedule, on the latest build of the branch (#2284): scheduled, a neutral ring with a clock; superseded,
 * a grey arrow.
 *
 * @param state `RUNNING`, `WAITING`, `STUCK`, `SCHEDULED` or `SUPERSEDED`
 * @param label Accessible name, such as "security-scan: running"
 * @param testId Test ID of the mark
 * @param hourglassTestId Test ID of the hourglass, when stuck
 */
export default function ValidationExpectationIcon({state, label, testId, hourglassTestId}) {
    const Glyph = GLYPHS[state]
    return (
        <span
            role="img"
            aria-label={label}
            data-testid={testId}
            className={`ot-validation-expectation ${CLASS_NAMES[state] ?? CLASS_NAMES.WAITING}`}
        >
            {
                Glyph &&
                <Glyph
                    aria-hidden="true"
                    focusable="false"
                    data-testid={state === 'STUCK' ? hourglassTestId : undefined}
                />
            }
        </span>
    )
}

/**
 * Hourglass badge on the status of a continuous validation which is stuck (#2283): it has a run, but
 * missed its scheduled runs since.
 */
export function ValidationExpectationStuckBadge({testId}) {
    return (
        <span className="ot-validation-expectation-badge" aria-hidden="true" data-testid={testId}>
            <FaHourglassHalf focusable="false"/>
        </span>
    )
}

/**
 * Running marker on the status of a validation being re-run (#2291): its pipeline started it again after its
 * last run, whose status the cell keeps.
 */
export function ValidationExpectationRunningBadge({testId}) {
    return (
        <span className="ot-validation-expectation-running-badge" aria-hidden="true" data-testid={testId}>
            <FaPlay focusable="false"/>
        </span>
    )
}
