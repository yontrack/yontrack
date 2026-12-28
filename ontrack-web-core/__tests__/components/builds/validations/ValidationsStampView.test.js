import "@testing-library/jest-dom"
import {fireEvent, render, screen, within} from "@testing-library/react"
import {parse} from "graphql"
import ValidationsStampView from "@components/builds/validations/ValidationsStampView"

const mockUseQuery = jest.fn()

jest.mock("../../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
}))

const PASSED = {id: 'PASSED', name: 'Passed', passed: true}
const FAILED = {id: 'FAILED', name: 'Failed', passed: false}

let nextRunId = 1

const run = (stamp, statusID, runOrder) => ({
    id: nextRunId++,
    key: `${stamp.id}-${runOrder}`,
    runOrder,
    runInfo: null,
    data: null,
    lastStatus: {
        creation: {time: '2026-12-26T15:20:00Z', user: 'ci-runner'},
        description: null,
        annotatedDescription: null,
        statusID,
    },
    validationStamp: stamp,
})

/**
 * A validation of `Build.validations`, its runs given by their status, newest first.
 */
const validation = (id, name, ...statuses) => {
    const stamp = {id, name, image: false, dataType: null}
    const counts = {}
    statuses.forEach(it => {
        counts[it.id] = counts[it.id] ?? {statusID: it, count: 0}
        counts[it.id].count++
    })
    return {
        validationStamp: stamp,
        runStatusCounts: Object.values(counts),
        validationRuns: statuses.map((it, index) => run(stamp, it, statuses.length - index)),
    }
}

const validations = [
    validation(1, 'BUILD', PASSED),
    validation(2, 'SOAK.TEST', PASSED, FAILED, PASSED, PASSED),
    validation(3, 'DEPLOY'),
]

/**
 * The view's own query returns the validations; the history of a stamp, its runs.
 */
const withData = (history = {runs: [], total: 0}) => mockUseQuery.mockImplementation((query, {dataFn}) => {
    if (query.includes('BuildValidationsPerStamp')) {
        return {data: dataFn({build: {validations}}), loading: false, finished: true}
    } else {
        return {data: history, loading: false, finished: true}
    }
})

const lastHistoryVariables = () => mockUseQuery.mock.calls
    .filter(([query]) => !query.includes('BuildValidationsPerStamp'))
    .at(-1)[1].variables

beforeEach(() => mockUseQuery.mockReset())

describe('ValidationsStampView', () => {

    it('lists one row per stamp, with its latest run', () => {
        withData()
        render(<ValidationsStampView build={{id: 10}} selected={[]} reloadCount={0}/>)
        expect(screen.getByTestId('build-validation-stamp-1')).toHaveTextContent('BUILD')
        const soak = screen.getByTestId('build-validation-stamp-2')
        expect(soak).toHaveTextContent('SOAK.TEST')
        expect(within(soak).getByTestId(`validation-run-table-status-${validations[1].validationRuns[0].id}`)).toHaveTextContent('Passed')
        expect(screen.getByTestId('build-validation-stamp-3')).toHaveTextContent('Not run')
    })

    it('declares each fragment of its query once, which the server requires', () => {
        withData()
        render(<ValidationsStampView build={{id: 10}} selected={[]} reloadCount={0}/>)
        const fragments = parse(mockUseQuery.mock.calls[0][0]).definitions
            .filter(it => it.kind === 'FragmentDefinition')
            .map(it => it.name.value)
        expect(fragments).toContain('ValidationChipStamp')
        expect(new Set(fragments).size).toBe(fragments.length)
    })

    it('asks for the runs of the strip, filtered on the stamp name', () => {
        withData()
        render(<ValidationsStampView build={{id: 10}} selected={[]} stampFilter=" Soak " reloadCount={0}/>)
        expect(mockUseQuery.mock.calls[0][1].variables).toEqual({buildId: 10, size: 20, validationStampFilter: 'Soak'})
    })

    it('has a toggle only for a stamp with several runs', () => {
        withData()
        render(<ValidationsStampView build={{id: 10}} selected={[]} reloadCount={0}/>)
        expect(screen.queryByTestId('build-validation-stamp-1-toggle')).not.toBeInTheDocument()
        expect(screen.getByTestId('build-validation-stamp-2-toggle')).toHaveAttribute('aria-expanded', 'false')
        expect(screen.queryByTestId('build-validation-stamp-3-toggle')).not.toBeInTheDocument()
    })

    it('shows the strip of the runs with its summary and the number of runs, not for a stamp without a run', () => {
        withData()
        render(<ValidationsStampView build={{id: 10}} selected={[]} reloadCount={0}/>)
        const strip = screen.getByTestId('build-validation-stamp-2-strip')
        expect(strip).toHaveAccessibleName('Last 4 runs of SOAK.TEST: 3 passed, 1 failed')
        expect(strip).toHaveTextContent('4 runs')
        expect(screen.getByTestId('build-validation-stamp-1-strip')).not.toHaveTextContent('run')
        expect(screen.queryByTestId('build-validation-stamp-3-strip')).not.toBeInTheDocument()
    })

    it('opens the history of a stamp, without its latest run', () => {
        const soak = validations[1].validationRuns
        // The history query returns the latest run too, being newest first
        withData({runs: [soak[0], soak[1], soak[2]], total: 4})
        render(<ValidationsStampView build={{id: 10}} selected={[]} reloadCount={0}/>)
        const toggle = screen.getByTestId('build-validation-stamp-2-toggle')
        expect(toggle).not.toHaveAttribute('aria-controls')
        fireEvent.click(toggle)
        expect(toggle).toHaveAttribute('aria-expanded', 'true')
        expect(toggle).toHaveAttribute('aria-controls', 'build-validation-stamp-2-history')
        expect(lastHistoryVariables()).toEqual({
            buildId: 10,
            size: 11,
            statuses: null,
            validationStamp: 'SOAK.TEST',
            validationStampFilter: null,
        })
        const history = screen.getByTestId('build-validation-stamp-2-history')
        expect(within(history).queryByTestId(`build-validation-run-${soak[0].id}`)).not.toBeInTheDocument()
        expect(within(history).getByTestId(`build-validation-run-${soak[1].id}`)).toBeInTheDocument()
        expect(screen.getByTestId('build-validations-stamp-2-more')).toHaveTextContent('Load more (1 left)')
    })

    it('loads the whole history, the latest run left out of the count', () => {
        const soak = validations[1].validationRuns
        withData({runs: soak, total: 4})
        render(<ValidationsStampView build={{id: 10}} selected={[]} reloadCount={0}/>)
        fireEvent.click(screen.getByTestId('build-validation-stamp-2-toggle'))
        expect(screen.queryByTestId('build-validations-stamp-2-more')).not.toBeInTheDocument()
    })

    it('restricts the history to the selected statuses, keeping the runs older than a latest run in another status', () => {
        const failedRun = validations[1].validationRuns[1]
        withData({runs: [failedRun], total: 1})
        render(<ValidationsStampView build={{id: 10}} selected={['FAILED', 'NOT_RUN']} reloadCount={0}/>)
        expect(screen.queryByTestId('build-validation-stamp-1')).not.toBeInTheDocument()
        expect(screen.getByTestId('build-validation-stamp-3')).toHaveTextContent('Not run')
        fireEvent.click(screen.getByTestId('build-validation-stamp-2-toggle'))
        expect(lastHistoryVariables().statuses).toEqual(['FAILED'])
        // The latest run of SOAK.TEST passed: its failure is the first run of the history
        expect(within(screen.getByTestId('build-validation-stamp-2-history')).getByTestId(`build-validation-run-${failedRun.id}`)).toBeInTheDocument()
        expect(screen.queryByTestId('build-validations-stamp-2-more')).not.toBeInTheDocument()
    })

    it('has no toggle when no other run is in the selected statuses', () => {
        withData()
        render(<ValidationsStampView build={{id: 10}} selected={['PASSED']} reloadCount={0}/>)
        // BUILD has a single run, and SOAK.TEST other passed runs
        expect(screen.queryByTestId('build-validation-stamp-1-toggle')).not.toBeInTheDocument()
        expect(screen.getByTestId('build-validation-stamp-2-toggle')).toBeInTheDocument()
    })

    it('says when the quick filters keep no stamp', () => {
        withData()
        render(<ValidationsStampView build={{id: 10}} selected={['WARNING']} reloadCount={0}/>)
        expect(screen.getByTestId('build-validations-empty')).toHaveTextContent('No validation with the selected statuses.')
    })

    it('says when the stamp filter and the quick filters together keep nothing', () => {
        mockUseQuery.mockImplementation((query, {dataFn}) => ({data: dataFn({build: {validations: [validations[0]]}}), loading: false, finished: true}))
        render(<ValidationsStampView build={{id: 10}} selected={['FAILED']} stampFilter="BUI" reloadCount={0}/>)
        expect(screen.getByTestId('build-validations-empty')).toHaveTextContent('No validation matches \u201cBUI\u201d with the selected statuses.')
    })

    it('says when the stamp filter matches nothing', () => {
        mockUseQuery.mockImplementation((query, {dataFn}) => ({data: dataFn({build: {validations: []}}), loading: false, finished: true}))
        render(<ValidationsStampView build={{id: 10}} selected={[]} stampFilter="zzz" reloadCount={0}/>)
        expect(screen.getByTestId('build-validations-empty')).toHaveTextContent('No validation matches “zzz”')
    })
})
