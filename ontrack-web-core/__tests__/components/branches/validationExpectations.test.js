import {
    expectationOf,
    expectationReasonText,
    minutesText,
    rowExpectationSummary,
} from "@components/branches/validationExpectations";

const inFlight = {validationStampId: 10, state: 'IN_FLIGHT', elapsedMinutes: 23, requiredBy: ['SILVER'], historyRuns: 0, historyBuilds: 0}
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

    test('the row label is in flight when nothing is stuck', () => {
        expect(rowExpectationSummary({validationExpectations: [inFlight]})).toEqual({
            state: 'IN_FLIGHT',
            label: 'In flight · 23 min',
            expectations: [inFlight],
        })
    })

    test('stuck wins over in flight in the row label, timed from the creation of the build', () => {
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
})
