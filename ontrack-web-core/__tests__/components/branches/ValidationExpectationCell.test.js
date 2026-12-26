import "@testing-library/jest-dom"
import {act, fireEvent, render, screen, within} from "@testing-library/react"

// antd reads the responsive breakpoints; jsdom ships no `matchMedia`.
Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: jest.fn().mockImplementation(query => ({
        matches: false,
        media: query,
        onchange: null,
        addListener: jest.fn(),
        removeListener: jest.fn(),
        addEventListener: jest.fn(),
        removeEventListener: jest.fn(),
        dispatchEvent: jest.fn(),
    })),
})

/**
 * Cells of validations which a build is expected to get and which have not reported (#2283): their
 * look, their accessible name and the State section of their hover card.
 */

// History (#2278) and run data (#2279) loaded by the hover card, set by the tests which need them
let mockHistory = null
let mockRunData = null

jest.mock("../../../components/services/GraphQL", () => ({
    useQuery: (query, {initialData = null, condition = true} = {}) => ({
        data: condition ?
            ((String(query).includes('ValidationRunCellRunData') ? mockRunData : mockHistory) ?? initialData) :
            initialData,
        loading: false,
        error: null,
        finished: condition,
    }),
    callGraphQL: jest.fn(),
}))

jest.mock("../../../components/validationRuns/ValidationRunHistoryDialog", () => ({
    __esModule: true,
    useValidationRunHistoryDialog: () => ({start: jest.fn()}),
    default: () => null,
}))

jest.mock("../../../components/builds/BuildValidateDialog", () => ({
    __esModule: true,
    useBuildValidateDialog: () => ({start: jest.fn()}),
    default: () => null,
}))

jest.mock("../../../components/common/actors/ActorBadge", () => ({
    __esModule: true,
    default: ({signature, prefix}) => <span>{prefix} {signature.user}</span>,
}))

import ValidationRunCell from "@components/branches/ValidationRunCell"
import {RefDataContext} from "@components/providers/RefDataProvider"

const validationRunStatuses = {
    getAccessibleStatuses: () => [],
    roots: [],
    list: [],
}

const validationStamp = {id: 10, name: 'security-scan', image: false, description: 'Scans the image'}

const expectation = {
    validationStampId: 10,
    state: 'WAITING',
    requiredBy: ['SILVER'],
    historyRuns: 6,
    historyBuilds: 7,
    elapsedMinutes: 23,
    limitMinutes: 30,
    limitBuilds: 6,
    missedScheduledRuns: null,
}

const buildWith = (expectations, validationRuns = []) => ({
    id: 1,
    name: '1.2.3',
    validations: [{validationStamp, validationRuns}],
    validationExpectations: expectations,
    authorizations: [],
})

const renderCell = (build, stamp = validationStamp) => render(
    <RefDataContext.Provider value={{validationRunStatuses}}>
        <ValidationRunCell build={build} validationStamp={stamp}/>
    </RefDataContext.Provider>
)

const elapse = () => act(() => {
    jest.advanceTimersByTime(1000)
})

beforeEach(() => {
    jest.useFakeTimers()
    // A fixed now, before the scheduled runs of the tests (#2284)
    jest.setSystemTime(new Date('2026-12-22T12:00:00Z'))
})

afterEach(() => {
    jest.useRealTimers()
})

describe('an expected validation which has not reported', () => {

    it('is drawn waiting, without an hourglass', () => {
        renderCell(buildWith([expectation]))
        const cell = screen.getByRole('img', {name: 'security-scan: waiting'})
        expect(cell).toHaveAttribute('data-testid', 'validation-expectation-waiting-1-10')
        expect(screen.queryByTestId('validation-expectation-hourglass-1-10')).not.toBeInTheDocument()
    })

    it('is drawn stuck, with an hourglass', () => {
        renderCell(buildWith([{...expectation, state: 'STUCK', elapsedMinutes: 130}]))
        expect(screen.getByRole('img', {name: 'security-scan: stuck'})).toBeInTheDocument()
        expect(screen.getByTestId('validation-expectation-hourglass-1-10')).toBeInTheDocument()
    })

    it('says in its hover card why it is expected, how long it waits and its limit', () => {
        renderCell(buildWith([{...expectation, state: 'STUCK', elapsedMinutes: 130}]))
        fireEvent.mouseEnter(screen.getByRole('img', {name: 'security-scan: stuck'}))
        elapse()
        const state = screen.getByTestId('validation-run-cell-card-state')
        expect(state).toHaveTextContent('Stuck')
        expect(state).toHaveTextContent('Required by SILVER · ran on 6 of the last 7 builds')
        expect(state).toHaveTextContent('Waiting for 2 h 10 min')
        expect(state).toHaveTextContent('Limit 30 min, learned from 6 builds')
    })

    it('says when no limit is learned yet', () => {
        renderCell(buildWith([{...expectation, limitMinutes: null, limitBuilds: 2}]))
        fireEvent.mouseEnter(screen.getByRole('img', {name: 'security-scan: waiting'}))
        elapse()
        expect(screen.getByTestId('validation-run-cell-card-state')).toHaveTextContent('No limit yet (fewer than 5 builds)')
    })

    it('is drawn as a plain cell when not expected', () => {
        renderCell(buildWith([]))
        expect(screen.queryByRole('img', {name: /waiting|running|stuck/})).not.toBeInTheDocument()
    })
})

describe('a validation reported as started by its pipeline (#2291)', () => {

    const running = {
        ...expectation,
        state: 'RUNNING',
        requiredBy: [],
        historyRuns: 0,
        historyBuilds: 0,
        elapsedMinutes: 12,
        limitMinutes: 30,
        limitBuilds: 8,
        limitFrom: 'START',
        startedAt: '2026-12-22T11:48:00',
        startUrl: 'https://ci.example.com/run/1',
        rerun: false,
    }

    it('is drawn running, and says since when, its limit and where the pipeline run is', () => {
        renderCell(buildWith([running]))
        const cell = screen.getByRole('img', {name: 'security-scan: running'})
        expect(cell).toHaveAttribute('data-testid', 'validation-expectation-running-1-10')
        expect(cell).toHaveClass('ot-validation-expectation-running')
        fireEvent.mouseEnter(cell)
        elapse()
        const state = screen.getByTestId('validation-run-cell-card-state')
        expect(state).toHaveTextContent('Running')
        expect(state).toHaveTextContent('Started by its pipeline')
        expect(state).toHaveTextContent('Running for 12 min, since its start')
        expect(state).toHaveTextContent('Limit 30 min, learned from 8 started builds')
        expect(screen.getByRole('link', {name: 'Open the pipeline run'})).toHaveAttribute('href', 'https://ci.example.com/run/1')
    })

    it('times a running validation from the creation of the build when the limit comes from there', () => {
        renderCell(buildWith([{...running, limitFrom: 'BUILD', limitMinutes: null, limitBuilds: 2, elapsedMinutes: 40, startUrl: null}]))
        fireEvent.mouseEnter(screen.getByRole('img', {name: 'security-scan: running'}))
        elapse()
        const state = screen.getByTestId('validation-run-cell-card-state')
        expect(state).toHaveTextContent('Running for 40 min, since the creation of the build')
        expect(screen.queryByRole('link', {name: 'Open the pipeline run'})).not.toBeInTheDocument()
    })

    it('says a started validation which is stuck has had no result, rather than running', () => {
        renderCell(buildWith([{...running, state: 'STUCK', stuckReason: 'LIMIT', elapsedMinutes: 45}]))
        fireEvent.mouseEnter(screen.getByRole('img', {name: 'security-scan: stuck'}))
        elapse()
        const state = screen.getByTestId('validation-run-cell-card-state')
        expect(state).toHaveTextContent('No result for 45 min, since its start')
        expect(state).not.toHaveTextContent('Running for')
    })

    it('keeps the status of a re-run, with a running marker, and says it is re-running', () => {
        const run = {
            id: 42,
            runInfo: null,
            lastStatus: {
                creation: {time: '2026-12-22T10:00:00Z', user: 'admin'},
                description: null,
                statusID: {id: 'FAILED', name: 'Failed'},
            },
        }
        renderCell(buildWith([{...running, rerun: true}], [run]))
        const trigger = screen.getByRole('button', {name: 'security-scan — Failed, re-running'})
        expect(screen.getByTestId('validation-expectation-running-badge-1-10')).toBeInTheDocument()
        fireEvent.mouseEnter(trigger)
        elapse()
        const state = screen.getByTestId('validation-run-cell-card-state')
        expect(state).toHaveTextContent('Re-running since')
    })
})

describe('a continuous validation which missed its scheduled runs', () => {

    const run = {
        id: 42,
        runInfo: {runTime: 65},
        lastStatus: {
            creation: {time: '2026-12-01T10:00:00Z', user: 'admin'},
            description: null,
            statusID: {id: 'PASSED', name: 'Passed'},
        },
    }

    it('keeps its status, with an hourglass, and says so in its name and its hover card', () => {
        renderCell(buildWith([{...expectation, state: 'STUCK', missedScheduledRuns: 2, nextExpectedRun: '2026-12-01T10:15:00'}], [run]))
        const trigger = screen.getByRole('button', {name: 'security-scan — Passed, stuck'})
        expect(screen.getByTestId('validation-expectation-hourglass-1-10')).toBeInTheDocument()
        fireEvent.mouseEnter(trigger)
        elapse()
        const state = screen.getByTestId('validation-run-cell-card-state')
        expect(state).toHaveTextContent('2 missed scheduled runs')
        expect(state).toHaveTextContent('Next expected run')
    })
})

describe('a validation which only runs on a schedule, on the latest build (#2284)', () => {

    const nightly = {
        ...validationStamp,
        validationSchedule: {
            runsOn: 'LATEST_BUILD',
            description: 'Every day at 02:00 (UTC)',
            timeZone: 'UTC',
            triggerUrl: 'https://ci.example.com/nightly',
            triggerText: 'gh workflow run nightly.yml',
        },
    }

    const scheduled = {
        ...expectation,
        state: 'SCHEDULED',
        requiredBy: [],
        historyRuns: 0,
        historyBuilds: 0,
        limitMinutes: 60,
        limitBuilds: 5,
        scheduledRun: '2026-12-23T02:00:00',
        nextRun: '2026-12-23T02:00:00',
        typicalDurationMinutes: 40,
        lastRun: {
            id: 5,
            creation: {time: '2026-12-22T02:40:00'},
            build: {id: 0, name: '1.2.2'},
            lastStatus: {statusID: {id: 'PASSED', name: 'Passed'}},
        },
    }

    it('is drawn scheduled, with a clock, and says when it is expected and how to trigger it', () => {
        renderCell(buildWith([scheduled]), nightly)
        const cell = screen.getByRole('img', {name: 'security-scan: scheduled'})
        expect(cell).toHaveAttribute('data-testid', 'validation-expectation-scheduled-1-10')
        expect(cell).toHaveClass('ot-validation-expectation-scheduled')
        fireEvent.mouseEnter(cell)
        elapse()
        const state = screen.getByTestId('validation-run-cell-card-state')
        expect(state).toHaveTextContent('Scheduled')
        expect(state).toHaveTextContent('Runs on a schedule on the latest build of the branch (Every day at 02:00 (UTC))')
        expect(screen.getByTestId('validation-run-cell-card-state-next-run')).toHaveTextContent('usually reports 40 min later')
        expect(screen.getByTestId('validation-manual-trigger')).toHaveTextContent('gh workflow run nightly.yml')
        expect(screen.getByRole('link', {name: 'Open the job'})).toHaveAttribute('href', 'https://ci.example.com/nightly')
        expect(screen.getByTestId('validation-run-cell-card-state-last-run')).toHaveTextContent('on 1.2.2 · Passed')
    })

    it('is drawn superseded, with an arrow, naming the newer build which got the run', () => {
        renderCell(buildWith([{...scheduled, state: 'SUPERSEDED', supersededByBuildName: '1.2.4'}]), nightly)
        const cell = screen.getByRole('img', {name: 'security-scan: superseded'})
        expect(cell).toHaveClass('ot-validation-expectation-superseded')
        fireEvent.mouseEnter(cell)
        elapse()
        expect(screen.getByTestId('validation-run-cell-card-state-superseded'))
            .toHaveTextContent('Not run: the scheduled run went to a newer build (1.2.4)')
        expect(screen.getByTestId('validation-manual-trigger')).toBeInTheDocument()
    })

    it('is drawn stuck when its scheduled run has not reported', () => {
        renderCell(buildWith([{...scheduled, state: 'STUCK', stuckReason: 'SCHEDULED_RUN_MISSED', scheduledRun: '2026-12-22T02:00:00'}]), nightly)
        const cell = screen.getByRole('img', {name: 'security-scan: stuck'})
        expect(screen.getByTestId('validation-expectation-hourglass-1-10')).toBeInTheDocument()
        fireEvent.mouseEnter(cell)
        elapse()
        expect(screen.getByTestId('validation-run-cell-card-state-late')).toHaveTextContent('has not reported')
        expect(screen.getByTestId('validation-run-cell-card-state-late')).toHaveTextContent('(limit 1 h)')
    })

    it('says when the scheduled run started, once it has, while it is still within its limit', () => {
        renderCell(buildWith([{...scheduled, scheduledRun: '2026-12-22T02:00:00'}]), nightly)
        fireEvent.mouseEnter(screen.getByRole('img', {name: 'security-scan: scheduled'}))
        elapse()
        expect(screen.getByTestId('validation-run-cell-card-state-next-run')).toHaveTextContent('The scheduled run started at')
    })

    it('has no manual trigger when the schedule has none', () => {
        renderCell(buildWith([scheduled]), {...nightly, validationSchedule: {...nightly.validationSchedule, triggerUrl: null, triggerText: null}})
        fireEvent.mouseEnter(screen.getByRole('img', {name: 'security-scan: scheduled'}))
        elapse()
        expect(screen.queryByTestId('validation-manual-trigger')).not.toBeInTheDocument()
    })
})

describe('an expected validation which ran on a newer build (#2294)', () => {

    const superseded = {
        ...expectation,
        state: 'SUPERSEDED',
        limitMinutes: null,
        limitBuilds: 0,
        supersededByBuildName: '1.2.4',
    }

    it('is drawn superseded, with an arrow, naming the newer build which got the run and why it was expected', () => {
        renderCell(buildWith([superseded]), validationStamp)
        const cell = screen.getByRole('img', {name: 'security-scan: superseded'})
        expect(cell).toHaveClass('ot-validation-expectation-superseded')
        fireEvent.mouseEnter(cell)
        elapse()
        const state = screen.getByTestId('validation-run-cell-card-state')
        expect(state).toHaveTextContent('Superseded')
        expect(state).toHaveTextContent('Required by SILVER · ran on 6 of the last 7 builds')
        expect(screen.getByTestId('validation-run-cell-card-state-superseded'))
            .toHaveTextContent('Not run on this build: security-scan ran on a newer build, 1.2.4')
        expect(state).not.toHaveTextContent('Waiting for')
        expect(screen.queryByTestId('validation-run-cell-card-state-limit')).not.toBeInTheDocument()
        expect(screen.queryByTestId('validation-manual-trigger')).not.toBeInTheDocument()
    })

    it('says the same, without any manual trigger, for a continuous stamp', () => {
        const continuous = {...validationStamp, validationSchedule: {runsOn: 'SAME_BUILD', triggerText: 'run it'}}
        renderCell(buildWith([superseded]), continuous)
        fireEvent.mouseEnter(screen.getByRole('img', {name: 'security-scan: superseded'}))
        elapse()
        expect(screen.getByTestId('validation-run-cell-card-state-superseded'))
            .toHaveTextContent('Not run on this build: security-scan ran on a newer build, 1.2.4')
        expect(screen.queryByTestId('validation-manual-trigger')).not.toBeInTheDocument()
    })
})
