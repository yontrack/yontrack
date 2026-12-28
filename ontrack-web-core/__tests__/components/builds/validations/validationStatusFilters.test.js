import {
    isGroupCollapsedByDefault,
    isShown,
    matchesStampFilter,
    NOT_RUN,
    orderStatusGroups,
    stampFilterVariable,
    statusChips,
    tableStatusFilter,
    toggleStatusFilter,
    totalRuns,
} from "@components/builds/validations/validationStatusFilters"

const status = (id, passed, count) => ({statusID: {id, name: id.charAt(0) + id.slice(1).toLowerCase(), passed}, count})

const summary = {
    statuses: [
        status('PASSED', true, 9),
        status('RUNNING', null, 1),
        status('WARNING', false, 1),
        status('FIXED', true, 1),
        status('FAILED', false, 2),
    ],
    notRunCount: 1,
}

describe('status quick filters', () => {

    it('turns a filter on and off', () => {
        expect(toggleStatusFilter([], 'FAILED')).toEqual(['FAILED'])
        expect(toggleStatusFilter(['FAILED'], 'FAILED')).toEqual([])
    })

    it('combines several filters', () => {
        const selected = toggleStatusFilter(toggleStatusFilter([], 'FAILED'), NOT_RUN)
        expect(selected).toEqual(['FAILED', NOT_RUN])
        expect(isShown(selected, 'FAILED')).toBe(true)
        expect(isShown(selected, NOT_RUN)).toBe(true)
        expect(isShown(selected, 'PASSED')).toBe(false)
    })

    it('shows everything when nothing is selected', () => {
        expect(isShown([], 'PASSED')).toBe(true)
        expect(isShown([], NOT_RUN)).toBe(true)
    })

    it('gives one chip per status of the summary, in the order of the groups, Not run last', () => {
        expect(statusChips(summary).map(it => [it.key, it.count])).toEqual([
            ['WARNING', 1],
            ['FAILED', 2],
            ['RUNNING', 1],
            ['FIXED', 1],
            ['PASSED', 9],
            [NOT_RUN, 1],
        ])
    })

    it('has no Not run chip when every stamp has a run', () => {
        expect(statusChips({...summary, notRunCount: 0}).map(it => it.key)).not.toContain(NOT_RUN)
    })

    it('has no chip without a summary', () => {
        expect(statusChips(undefined)).toEqual([])
    })

    it('counts the runs of the summary', () => {
        expect(totalRuns(summary)).toBe(14)
        expect(totalRuns(undefined)).toBe(0)
    })

    it('filters the table on the selected statuses, never on Not run', () => {
        expect(tableStatusFilter([])).toBeNull()
        expect(tableStatusFilter(['FAILED', NOT_RUN])).toEqual(['FAILED'])
        expect(tableStatusFilter([NOT_RUN])).toEqual([])
    })
})

describe('order of the status groups', () => {

    it('puts the failures first, PASSED last, keeping the order of the summary within a tier', () => {
        expect(orderStatusGroups(summary.statuses).map(it => it.statusID.id))
            .toEqual(['WARNING', 'FAILED', 'RUNNING', 'FIXED', 'PASSED'])
    })

    it('leaves out the statuses without any run', () => {
        expect(orderStatusGroups([status('FAILED', false, 0), status('PASSED', true, 1)]).map(it => it.statusID.id))
            .toEqual(['PASSED'])
    })

    it('collapses only the passed runs by default', () => {
        expect(isGroupCollapsedByDefault('PASSED')).toBe(true)
        expect(isGroupCollapsedByDefault('FAILED')).toBe(false)
        expect(isGroupCollapsedByDefault(NOT_RUN)).toBe(false)
    })
})

describe('stamp filter', () => {

    it('is trimmed, and null when blank', () => {
        expect(stampFilterVariable(' unit ')).toBe('unit')
        expect(stampFilterVariable('   ')).toBeNull()
        expect(stampFilterVariable(null)).toBeNull()
    })

    it('matches a part of the name, whatever the case', () => {
        expect(matchesStampFilter('Unit-Tests', 'unit')).toBe(true)
        expect(matchesStampFilter('unit-tests', 'TESTS')).toBe(true)
        expect(matchesStampFilter('lint', 'unit')).toBe(false)
        expect(matchesStampFilter('lint', '')).toBe(true)
    })
})
