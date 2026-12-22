/**
 * The validations a build is expected to get and which have not reported (#2283): in flight, or stuck
 * beyond the limit learned from their history. The server decides; this only reads what it says
 * (`Build.validationExpectations`).
 */

/**
 * Display of the states, as the cells, the row label, the hover cards and the auto promotion conditions
 * write them: their `label`, and the `color` of their tag.
 */
export const EXPECTATION_DISPLAY = {
    IN_FLIGHT: {label: 'In flight', color: 'processing'},
    STUCK: {label: 'Stuck', color: 'warning'},
    // Validations which only run on a schedule, on the latest build of the branch (#2284)
    SCHEDULED: {label: 'Scheduled', color: 'geekblue'},
    SUPERSEDED: {label: 'Superseded', color: 'default'},
}

/**
 * States which the row label of a build counts: a validation waiting for its schedule, or superseded, is
 * neither in flight nor stuck (#2284).
 */
const ROW_STATES = ['IN_FLIGHT', 'STUCK']

/**
 * Whether a validation stamp only runs on a schedule, on the latest build of the branch (#2284).
 *
 * @param validationStamp Validation stamp, with its `validationSchedule` when loaded
 */
export const isScheduledOnLatestBuild = validationStamp =>
    validationStamp?.validationSchedule?.runsOn === 'LATEST_BUILD'

/**
 * Minimum number of builds with a run of a validation stamp for the server to learn its limit, as
 * `ValidationExpectations.LIMIT_MIN_BUILDS` sets it.
 */
export const LIMIT_MIN_BUILDS = 5

/**
 * Expectation of a validation stamp for a build, or null when the build is not expected to get it.
 *
 * @param build Build, with its `validationExpectations` when loaded
 * @param validationStampId ID of the validation stamp
 */
export const expectationOf = (build, validationStampId) =>
    (build.validationExpectations ?? []).find(it => String(it.validationStampId) === String(validationStampId)) ?? null

/**
 * A number of minutes, in hours and minutes: "23 min", "1 h", "2 h 10 min".
 */
export const minutesText = minutes => {
    const hours = Math.floor(minutes / 60)
    const rest = minutes % 60
    if (hours === 0) return `${rest} min`
    if (rest === 0) return `${hours} h`
    return `${hours} h ${rest} min`
}

/**
 * The label of a build's row: "In flight · 23 min" or "Stuck · 2 h 10 min", timed from the creation of the
 * build, stuck winning over in flight.
 *
 * @param build Build, with its `validationExpectations` when loaded
 * @return `state`, `label` and the `expectations`, or null when nothing is expected
 */
export const rowExpectationSummary = build => {
    const expectations = (build.validationExpectations ?? []).filter(it => ROW_STATES.includes(it.state))
    if (expectations.length === 0) return null
    const state = expectations.some(it => it.state === 'STUCK') ? 'STUCK' : 'IN_FLIGHT'
    const elapsed = Math.max(...expectations.map(it => it.elapsedMinutes))
    return {
        state,
        label: `${EXPECTATION_DISPLAY[state].label} · ${minutesText(elapsed)}`,
        expectations,
    }
}

/**
 * Why a validation is expected: the promotions requiring it, and how often it ran on the preceding builds.
 */
export const expectationReasonText = expectation => {
    const parts = []
    if (expectation.requiredBy.length > 0) {
        parts.push(`required by ${expectation.requiredBy.join(', ')}`)
    }
    if (expectation.historyBuilds > 0 && expectation.historyRuns > 0) {
        parts.push(`ran on ${expectation.historyRuns} of the last ${expectation.historyBuilds} builds`)
    }
    const text = parts.join(' · ')
    return text.charAt(0).toUpperCase() + text.slice(1)
}

/**
 * GraphQL fields of `Build.validationExpectations`.
 */
export const gqlValidationExpectationFields = `
    validationStampId
    state
    requiredBy
    historyRuns
    historyBuilds
    elapsedMinutes
    limitMinutes
    limitBuilds
    missedScheduledRuns
    nextExpectedRun
    stuckReason
    scheduledRun
    nextRun
    typicalDurationMinutes
    supersededByBuildName
    lastRun {
        id
        creation {
            time
        }
        build {
            id
            name
            displayName
        }
        lastStatus {
            statusID {
                id
                name
            }
        }
    }
`

/**
 * GraphQL fields of `ValidationStamp.validationSchedule` which the branch builds view reads (#2284).
 */
export const gqlValidationScheduleFields = `
    validationSchedule {
        runsOn
        description
        timeZone
        triggerUrl
        triggerText
    }
`
