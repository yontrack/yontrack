import {
    expectationOf,
    expectationReasonText,
    isScheduledOnLatestBuild,
    minutesText,
    rowExpectationSummary,
} from "@components/branches/validationExpectations";

const inFlight = {validationStampId: 10, state: 'WAITING', elapsedMinutes: 23, requiredBy: ['SILVER'], historyRuns: 0, historyBuilds: 0}
const stuck = {validationStampId: 11, state: 'STUCK', elapsedMinutes: 130, requiredBy: [], historyRuns: 18, historyBuilds: 20}

describe('validationExpectations', () => {

    test('a stamp without expectation has none', () => {
        expect(expectationOf({validationExpectations: [inFlight]}, 99)).toBeNull()
        expect(expectationOf({}, 10)).toBeNull()
    })

    test('the expectation of a stamp is found by its ID, whatever its type', () => {
        expect(expectationOf({validationExpectations: [inFlight, stuck]}, '11')).toBe(stuck)
    })

    test('minutes are written in hours and minutes', () => {
        expect(minutesText(0)).toBe('0 min')
        expect(minutesText(23)).toBe('23 min')
        expect(minutesText(60)).toBe('1 h')
        expect(minutesText(130)).toBe('2 h 10 min')
    })

    test('no row label without any expectation', () => {
        expect(rowExpectationSummary({validationExpectations: []})).toBeNull()
        expect(rowExpectationSummary({})).toBeNull()
    })

    test('the row label is waiting when nothing is stuck nor running', () => {
        expect(rowExpectationSummary({validationExpectations: [inFlight]})).toEqual({
            state: 'WAITING',
            label: 'Waiting · 23 min',
            expectations: [inFlight],
        })
    })

    test('stuck wins over waiting in the row label, timed from the creation of the build', () => {
        const summary = rowExpectationSummary({validationExpectations: [inFlight, {...stuck, elapsedMinutes: 23}]})
        expect(summary.state).toBe('STUCK')
        expect(summary.label).toBe('Stuck · 23 min')
    })

    test('why a validation is expected', () => {
        expect(expectationReasonText(inFlight)).toBe('Required by SILVER')
        expect(expectationReasonText(stuck)).toBe('Ran on 18 of the last 20 builds')
        expect(expectationReasonText({...inFlight, requiredBy: ['SILVER', 'GOLD'], historyRuns: 5, historyBuilds: 5}))
            .toBe('Required by SILVER, GOLD · ran on 5 of the last 5 builds')
    })

    test('a validation scheduled or superseded makes no row label (#2284)', () => {
        const scheduled = {validationStampId: 12, state: 'SCHEDULED', elapsedMinutes: 600, requiredBy: [], historyRuns: 0, historyBuilds: 0}
        const superseded = {...scheduled, state: 'SUPERSEDED'}
        expect(rowExpectationSummary({validationExpectations: [scheduled, superseded]})).toBeNull()
        expect(rowExpectationSummary({validationExpectations: [scheduled, inFlight]})).toEqual({
            state: 'WAITING',
            label: 'Waiting · 23 min',
            expectations: [inFlight],
        })
    })

    test('a validation stamp only running on the latest build (#2284)', () => {
        expect(isScheduledOnLatestBuild({validationSchedule: {runsOn: 'LATEST_BUILD'}})).toBe(true)
        expect(isScheduledOnLatestBuild({validationSchedule: {runsOn: 'SAME_BUILD'}})).toBe(false)
        expect(isScheduledOnLatestBuild({validationSchedule: null})).toBe(false)
        expect(isScheduledOnLatestBuild({})).toBe(false)
    })

    test('running wins over waiting in the row label, and stuck over both (#2291)', () => {
        const running = {...inFlight, validationStampId: 12, state: 'RUNNING', elapsedMinutes: 12}
        expect(rowExpectationSummary({validationExpectations: [inFlight, running]})).toEqual({
            state: 'RUNNING',
            label: 'Running · 12 min',
            expectations: [inFlight, running],
        })
        expect(rowExpectationSummary({validationExpectations: [running, stuck]}).state).toBe('STUCK')
    })

    test('a validation started by its pipeline says so (#2291)', () => {
        expect(expectationReasonText({...inFlight, requiredBy: [], startedAt: '2026-12-22T11:48:00'}))
            .toBe('Started by its pipeline')
        expect(expectationReasonText({...inFlight, startedAt: '2026-12-22T11:48:00'}))
            .toBe('Required by SILVER · started by its pipeline')
    })
})
