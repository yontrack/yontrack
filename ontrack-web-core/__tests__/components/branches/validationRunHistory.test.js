import {bucketCounts, earlierCounts, earlierCountsText, passRate} from "@components/branches/validationRunHistory";

const status = (id, passed = false) => ({id, name: id, passed})

const counts = [
    {statusID: status('PASSED', true), count: 18},
    {statusID: status('FIXED', true), count: 1},
    {statusID: status('WARNING'), count: 4},
    {statusID: status('FAILED'), count: 1},
    {statusID: status('INTERRUPTED'), count: 1},
]

describe('validationRunHistory', () => {

    it('groups the statuses into passed, warning and failed', () => {
        expect(bucketCounts(counts)).toEqual({passed: 19, warning: 4, failed: 2, total: 25})
    })

    it('counts nothing without any run', () => {
        expect(bucketCounts(undefined)).toEqual({passed: 0, warning: 0, failed: 0, total: 0})
        expect(bucketCounts([])).toEqual({passed: 0, warning: 0, failed: 0, total: 0})
    })

    it('leaves the latest run out of the earlier runs', () => {
        expect(earlierCounts(counts, status('PASSED', true))).toEqual({passed: 18, warning: 4, failed: 2, total: 24})
        expect(earlierCounts(counts, status('FAILED'))).toEqual({passed: 19, warning: 4, failed: 1, total: 24})
    })

    it('has no earlier run with a single run', () => {
        expect(earlierCounts([{statusID: status('FAILED'), count: 1}], status('FAILED')))
            .toEqual({passed: 0, warning: 0, failed: 0, total: 0})
    })

    it('computes the pass rate in percent, rounded', () => {
        expect(passRate({passed: 19, warning: 4, failed: 2, total: 25})).toBe(76)
        expect(passRate({passed: 2, warning: 0, failed: 1, total: 3})).toBe(67)
        expect(passRate({passed: 0, warning: 0, failed: 0, total: 0})).toBeNull()
    })

    it('describes the earlier warnings and failures', () => {
        expect(earlierCountsText({passed: 3, warning: 4, failed: 2, total: 9})).toBe('4 earlier warnings, 2 earlier failures')
        expect(earlierCountsText({passed: 3, warning: 1, failed: 0, total: 4})).toBe('1 earlier warning')
        expect(earlierCountsText({passed: 3, warning: 0, failed: 1, total: 4})).toBe('1 earlier failure')
        expect(earlierCountsText({passed: 3, warning: 0, failed: 0, total: 3})).toBe('')
    })
})
