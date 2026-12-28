import {
    historyCount,
    runCount,
    stampRows,
    stripRuns,
    stripSummary,
} from "@components/builds/validations/validationStampRows"
import {NOT_RUN} from "@components/builds/validations/validationStatusFilters"

const PASSED = {id: 'PASSED', name: 'Passed', passed: true}
const FAILED = {id: 'FAILED', name: 'Failed', passed: false}
const WARNING = {id: 'WARNING', name: 'Warning', passed: false}
const RUNNING = {id: 'RUNNING', name: 'Running', passed: null}

let nextRunId = 1

/**
 * A validation of `Build.validations`: runs given by their status, newest first.
 */
const validation = (name, ...statuses) => {
    const counts = {}
    statuses.forEach(it => {
        counts[it.id] = counts[it.id] ?? {statusID: it, count: 0}
        counts[it.id].count++
    })
    return {
        validationStamp: {id: name, name},
        runStatusCounts: Object.values(counts),
        validationRuns: statuses.map((statusID, index) => ({
            id: nextRunId++,
            runOrder: statuses.length - index,
            lastStatus: {statusID},
        })),
    }
}

const names = rows => rows.map(it => it.validationStamp.name)

describe('rows of the by stamp view', () => {

    it('keeps the stamp order when no latest run has failed', () => {
        const rows = stampRows([
            validation('BUILD', PASSED),
            validation('SOAK.TEST', PASSED, FAILED, PASSED),
            validation('PACKAGE', PASSED),
        ], [])
        expect(names(rows)).toEqual(['BUILD', 'SOAK.TEST', 'PACKAGE'])
    })

    it('puts first the stamps whose latest run has not passed, then the others, then the stamps without a run', () => {
        const rows = stampRows([
            validation('DEPLOY'),
            validation('BUILD', PASSED),
            validation('SONAR', WARNING),
            validation('SOAK.TEST', FAILED, PASSED),
            validation('RUNNING.ONE', RUNNING),
            validation('UNIT', FAILED),
        ], [])
        expect(names(rows)).toEqual(['SONAR', 'SOAK.TEST', 'UNIT', 'BUILD', 'RUNNING.ONE', 'DEPLOY'])
    })

    it('reads whether the latest run passed from the counts, its own status not saying it', () => {
        // As loaded by the ValidationRunTableContent fragment: the status of a run has no passed flag
        const withoutPassed = (v) => ({
            ...v,
            validationRuns: v.validationRuns.map(run => ({
                ...run,
                lastStatus: {statusID: {id: run.lastStatus.statusID.id, name: run.lastStatus.statusID.name}},
            })),
        })
        const rows = stampRows([
            withoutPassed(validation('BUILD', PASSED)),
            withoutPassed(validation('SONAR', WARNING)),
        ], [])
        expect(names(rows)).toEqual(['SONAR', 'BUILD'])
    })

    it('ranks a stamp on its latest run only', () => {
        const rows = stampRows([
            validation('BUILD', PASSED),
            validation('SOAK.TEST', PASSED, FAILED, FAILED),
        ], [])
        expect(names(rows)).toEqual(['BUILD', 'SOAK.TEST'])
    })

    it('keeps the stamps with at least one run in a selected status', () => {
        const rows = stampRows([
            validation('BUILD', PASSED),
            validation('SOAK.TEST', PASSED, FAILED, PASSED),
            validation('DEPLOY'),
        ], ['FAILED'])
        expect(names(rows)).toEqual(['SOAK.TEST'])
    })

    it('keeps the stamps without a run for NOT_RUN', () => {
        const rows = stampRows([
            validation('BUILD', PASSED),
            validation('DEPLOY'),
        ], [NOT_RUN])
        expect(names(rows)).toEqual(['DEPLOY'])
    })

    it('combines the selected statuses', () => {
        const rows = stampRows([
            validation('BUILD', PASSED),
            validation('SONAR', WARNING),
            validation('DEPLOY'),
        ], ['WARNING', NOT_RUN])
        expect(names(rows)).toEqual(['SONAR', 'DEPLOY'])
    })

    it('has nothing for no validation', () => {
        expect(stampRows(undefined, [])).toEqual([])
    })
})

describe('run strip', () => {

    it('counts all the runs of the stamp, beyond the loaded ones', () => {
        const soak = validation('SOAK.TEST', PASSED, FAILED)
        soak.runStatusCounts = [{statusID: PASSED, count: 37}, {statusID: FAILED, count: 3}]
        expect(runCount(soak)).toBe(40)
    })

    it('lists the runs oldest first, at most 20', () => {
        const statuses = Array.from({length: 25}, (_, i) => (i === 0 ? FAILED : PASSED))
        const runs = stripRuns(validation('SOAK.TEST', ...statuses))
        expect(runs).toHaveLength(20)
        expect(runs[0].runOrder).toBe(6)
        expect(runs[19].runOrder).toBe(25)
        expect(runs[19].lastStatus.statusID.id).toBe('FAILED')
    })

    it('summarises the strip, the most frequent status first', () => {
        const runs = stripRuns(validation('SOAK.TEST', FAILED, PASSED, PASSED, WARNING, PASSED))
        expect(stripSummary('SOAK.TEST', runs)).toBe('Last 5 runs of SOAK.TEST: 3 passed, 1 failed, 1 warning')
    })

    it('summarises a single run', () => {
        const runs = stripRuns(validation('BUILD', PASSED))
        expect(stripSummary('BUILD', runs)).toBe('Last run of BUILD: passed')
    })
})

describe('history of a stamp', () => {

    it('is all the runs but the latest, with no filter', () => {
        expect(historyCount(validation('SOAK.TEST', PASSED, FAILED, PASSED), [])).toBe(2)
    })

    it('is empty for a single run', () => {
        expect(historyCount(validation('BUILD', PASSED), [])).toBe(0)
    })

    it('counts the runs in the selected statuses, the latest one included when it is in them', () => {
        expect(historyCount(validation('SOAK.TEST', FAILED, PASSED, FAILED), ['FAILED'])).toBe(1)
    })

    it('counts the runs in the selected statuses, all of them when the latest one is not in them', () => {
        expect(historyCount(validation('SOAK.TEST', PASSED, FAILED, PASSED, FAILED), ['FAILED'])).toBe(2)
    })

    it('is empty when only the latest run is in the selected statuses', () => {
        expect(historyCount(validation('SOAK.TEST', FAILED, PASSED, PASSED), ['FAILED'])).toBe(0)
    })
})
