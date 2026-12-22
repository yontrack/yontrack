import {FaHourglassHalf} from "react-icons/fa";

/**
 * Mark of a validation which a build is expected to get and which has not reported (#2283), the size of
 * a status icon in the branch builds view (~22px).
 *
 * In flight, a static dashed blue circle: no animation, since nothing tells a running validation from a
 * waiting one. Stuck, an amber ring with an hourglass: the hourglass carries the meaning, not the colour
 * alone (WCAG 1.4.1).
 *
 * @param state `IN_FLIGHT` or `STUCK`
 * @param label Accessible name, such as "security-scan: in flight"
 * @param testId Test ID of the mark
 * @param hourglassTestId Test ID of the hourglass, when stuck
 */
export default function ValidationExpectationIcon({state, label, testId, hourglassTestId}) {
    const stuck = state === 'STUCK'
    return (
        <span
            role="img"
            aria-label={label}
            data-testid={testId}
            className={stuck ? 'ot-validation-expectation ot-validation-expectation-stuck' : 'ot-validation-expectation ot-validation-expectation-in-flight'}
        >
            {
                stuck &&
                <FaHourglassHalf aria-hidden="true" focusable="false" data-testid={hourglassTestId}/>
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
