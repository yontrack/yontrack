import {
    chmlStatus,
    chmlThresholdTexts,
    formatCount,
    metricsEntries,
    testSummaryRate,
    thresholdStatus,
    thresholdTexts,
    thresholdZones,
} from "@components/framework/validation-run-data/runDataModel"

/**
 * The logic behind the display of the run data types (#2279)
 */

describe('thresholdStatus', () => {

    it('fails below the failure threshold when a greater value is better', () => {
        const config = {warningThreshold: 70, failureThreshold: 50, okIfGreater: true}
        expect(thresholdStatus(config, 49)).toBe('FAILED')
        expect(thresholdStatus(config, 50)).toBe('WARNING')
        expect(thresholdStatus(config, 69)).toBe('WARNING')
        expect(thresholdStatus(config, 70)).toBe('PASSED')
    })

    it('fails above the failure threshold when a lower value is better', () => {
        const config = {warningThreshold: 20, failureThreshold: 30, okIfGreater: false}
        expect(thresholdStatus(config, 20)).toBe('PASSED')
        expect(thresholdStatus(config, 21)).toBe('WARNING')
        expect(thresholdStatus(config, 30)).toBe('WARNING')
        expect(thresholdStatus(config, 31)).toBe('FAILED')
    })

    it('takes a missing direction as "a greater value is better", as the server does', () => {
        expect(thresholdStatus({warningThreshold: 70, failureThreshold: 50}, 60)).toBe('WARNING')
    })

    it('ignores a missing threshold', () => {
        expect(thresholdStatus({warningThreshold: 70, okIfGreater: true}, 10)).toBe('WARNING')
        expect(thresholdStatus({failureThreshold: 50, okIfGreater: true}, 60)).toBe('PASSED')
    })

    it('has no status without a config', () => {
        expect(thresholdStatus(null, 10)).toBeNull()
        expect(thresholdStatus({}, 10)).toBeNull()
    })
})

describe('thresholdTexts', () => {

    it('says "below" when a greater value is better', () => {
        expect(thresholdTexts({warningThreshold: 70, failureThreshold: 50, okIfGreater: true}, '%'))
            .toEqual({warning: 'Warns below 70%', failure: 'Fails below 50%'})
    })

    it('says "above" when a lower value is better', () => {
        expect(thresholdTexts({warningThreshold: 20, failureThreshold: 30, okIfGreater: false}))
            .toEqual({warning: 'Warns above 20', failure: 'Fails above 30'})
    })

    it('leaves out a missing threshold', () => {
        expect(thresholdTexts({failureThreshold: 30, okIfGreater: false}))
            .toEqual({warning: null, failure: 'Fails above 30'})
        expect(thresholdTexts(null)).toEqual({warning: null, failure: null})
    })
})

describe('thresholdZones', () => {

    it('splits a 0-100 scale in failed, warning and passed zones when a greater value is better', () => {
        expect(thresholdZones({warningThreshold: 70, failureThreshold: 50, okIfGreater: true}, 64, 100)).toEqual({
            max: 100,
            zones: [
                {status: 'FAILED', from: 0, to: 50},
                {status: 'WARNING', from: 50, to: 70},
                {status: 'PASSED', from: 70, to: 100},
            ],
            ticks: [50, 70],
        })
    })

    it('puts the passed zone first when a lower value is better', () => {
        expect(thresholdZones({warningThreshold: 20, failureThreshold: 30, okIfGreater: false}, 27)).toEqual({
            max: 45,
            zones: [
                {status: 'PASSED', from: 0, to: 20},
                {status: 'WARNING', from: 20, to: 30},
                {status: 'FAILED', from: 30, to: 45},
            ],
            ticks: [20, 30],
        })
    })

    it('stretches the scale of a number past its value', () => {
        expect(thresholdZones({warningThreshold: 20, failureThreshold: 30, okIfGreater: false}, 90).max).toBe(135)
    })

    it('has no zones without a threshold', () => {
        expect(thresholdZones({okIfGreater: true}, 10)).toBeNull()
        expect(thresholdZones(null, 10)).toBeNull()
    })
})

describe('chmlStatus', () => {

    const config = {
        warningLevel: {level: 'HIGH', value: 2},
        failedLevel: {level: 'CRITICAL', value: 1},
    }

    it('fails on the failure level, and tells which level tripped', () => {
        expect(chmlStatus(config, {CRITICAL: 1, HIGH: 5})).toEqual({status: 'FAILED', level: 'CRITICAL'})
    })

    it('warns on the warning level', () => {
        expect(chmlStatus(config, {CRITICAL: 0, HIGH: 2})).toEqual({status: 'WARNING', level: 'HIGH'})
    })

    it('passes under both levels', () => {
        expect(chmlStatus(config, {CRITICAL: 0, HIGH: 1})).toEqual({status: 'PASSED', level: null})
    })

    it('ignores a level whose value is zero, as the server does', () => {
        expect(chmlStatus({...config, failedLevel: {level: 'CRITICAL', value: 0}}, {CRITICAL: 3, HIGH: 0}))
            .toEqual({status: 'PASSED', level: null})
    })

    it('has no status without a config', () => {
        expect(chmlStatus(null, {CRITICAL: 3})).toBeNull()
    })
})

describe('chmlThresholdTexts', () => {

    it('names the level and the count', () => {
        expect(chmlThresholdTexts({
            warningLevel: {level: 'HIGH', value: 5},
            failedLevel: {level: 'CRITICAL', value: 1},
        })).toEqual({warning: 'Warns at 5 High', failure: 'Fails at 1 Critical'})
    })

    it('leaves out a level whose value is zero', () => {
        expect(chmlThresholdTexts({
            warningLevel: {level: 'HIGH', value: 0},
            failedLevel: {level: 'CRITICAL', value: 1},
        })).toEqual({warning: null, failure: 'Fails at 1 Critical'})
    })
})

describe('testSummaryRate', () => {

    it('is the share of passed tests, to one decimal, floored', () => {
        expect(testSummaryRate({passed: 1184, skipped: 12, failed: 3})).toBe(98.7)
        expect(testSummaryRate({passed: 999, skipped: 0, failed: 1})).toBe(99.9)
    })

    it('never rounds up to 100% when a test did not pass', () => {
        expect(testSummaryRate({passed: 9999, skipped: 0, failed: 1})).toBe(99.9)
    })

    it('has no rate without tests', () => {
        expect(testSummaryRate({passed: 0, skipped: 0, failed: 0})).toBeNull()
    })
})

describe('metricsEntries', () => {

    it('sorts the metrics by name and caps them', () => {
        expect(metricsEntries({p95: 2, errors: 1, heap: 3, p50: 4}, 2)).toEqual({
            shown: [['errors', 1], ['heap', 3]],
            more: 2,
        })
    })

    it('shows them all under the cap', () => {
        expect(metricsEntries({b: 2, a: 1}, 8)).toEqual({shown: [['a', 1], ['b', 2]], more: 0})
    })

    it('copes with no metrics', () => {
        expect(metricsEntries(undefined, 8)).toEqual({shown: [], more: 0})
    })
})

describe('formatCount', () => {

    it('groups the thousands', () => {
        expect(formatCount(1199)).toBe('1,199')
        expect(formatCount(1840.2)).toBe('1,840.2')
        expect(formatCount(0.0021)).toBe('0.0021')
    })
})
