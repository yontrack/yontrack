/**
 * States of a promotion level which a build does not have (`NotGrantedPromotionState`, #2280), as the
 * medal and the popover title show them. The server decides which state applies, by precedence.
 */
const states = {
    FAILED: {label: 'Failed', color: 'error', className: 'ot-promotion-failed'},
    // A required validation only runs on a schedule, and its runs went to a newer build (#2284)
    SUPERSEDED: {label: 'Superseded', color: 'default', className: 'ot-promotion-superseded'},
    // A required validation is stuck or in flight (#2283)
    BLOCKED: {label: 'Blocked', color: 'warning', className: 'ot-promotion-blocked'},
    // A required validation only runs on a schedule, and waits for its scheduled run (#2284)
    SCHEDULED: {label: 'Scheduled', color: 'geekblue', className: 'ot-promotion-scheduled'},
    PENDING: {label: 'Pending', color: 'processing', className: 'ot-promotion-pending'},
    MISSING: {label: 'Missing'},
}

/**
 * State taken while the server has not said: missing.
 */
export const DEFAULT_NOT_GRANTED_STATE = 'MISSING'

/**
 * Display of a state - `label`, and the `color` of its chip and `className` of its medal when it has
 * some - or null for a state which is not known.
 */
export const notGrantedPromotionState = state => states[state] ?? null
