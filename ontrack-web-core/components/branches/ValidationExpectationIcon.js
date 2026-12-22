import {FaHourglassHalf, FaRegClock, FaShare} from "react-icons/fa";

/**
 * Glyph drawn inside the mark of each state, carrying its meaning without the colour (WCAG 1.4.1):
 * an hourglass when stuck, a clock when waiting for a scheduled run, a "passed on" arrow when the
 * scheduled runs went to a newer build (#2284). In flight has none: its dashed circle is enough.
 */
const GLYPHS = {
    STUCK: FaHourglassHalf,
    SCHEDULED: FaRegClock,
    SUPERSEDED: FaShare,
}

const CLASS_NAMES = {
    IN_FLIGHT: 'ot-validation-expectation-in-flight',
    STUCK: 'ot-validation-expectation-stuck',
    SCHEDULED: 'ot-validation-expectation-scheduled',
    SUPERSEDED: 'ot-validation-expectation-superseded',
}

/**
 * Mark of a validation which a build is expected to get and which has not reported, the size of a status
 * icon in the branch builds view (~22px).
 *
 * In flight (#2283), a static dashed blue circle: no animation, since nothing tells a running validation
 * from a waiting one. Stuck, an amber ring with an hourglass. For a validation which only runs on a
 * schedule, on the latest build of the branch (#2284): scheduled, a neutral ring with a clock; superseded,
 * a grey arrow.
 *
 * @param state `IN_FLIGHT`, `STUCK`, `SCHEDULED` or `SUPERSEDED`
 * @param label Accessible name, such as "security-scan: in flight"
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
            className={`ot-validation-expectation ${CLASS_NAMES[state] ?? CLASS_NAMES.IN_FLIGHT}`}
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
