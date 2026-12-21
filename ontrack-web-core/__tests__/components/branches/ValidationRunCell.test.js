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
 * The hover card of a validation cell in the branch builds view (#2277): it opens on hover and on
 * focus, and steps aside while the quick transition opened by a click is open.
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

const run = {
    id: 42,
    runInfo: {runTime: 65},
    lastStatus: {
        creation: {time: '2026-12-01T10:00:00Z', user: 'admin'},
        description: 'Two flaky tests',
        statusID: {id: 'WARNING', name: 'Warning'},
    },
}

const build = {
    id: 1,
    name: '1.2.3',
    validations: [{validationStamp, validationRuns: [run]}],
    authorizations: [],
}

const renderCell = () => render(
    <RefDataContext.Provider value={{validationRunStatuses}}>
        <ValidationRunCell build={build} validationStamp={validationStamp}/>
    </RefDataContext.Provider>
)

const trigger = () => screen.getByRole('button', {name: 'security-scan — Warning'})
const card = () => screen.queryByTestId('validation-run-cell-card-42')
const quickTransition = () => screen.queryByTestId('validation-run-quick-transition-42')

// Past antd's open and close delays
const elapse = () => act(() => {
    jest.advanceTimersByTime(1000)
})

const isShown = (element) => element && !element.closest('.ant-popover-hidden')

beforeEach(() => {
    jest.useFakeTimers()
})

afterEach(() => {
    jest.useRealTimers()
    mockHistory = null
    mockRunData = null
})

describe('the hover card of a validation cell', () => {

    it('is closed until the cell is hovered or focused', () => {
        renderCell()
        expect(card()).not.toBeInTheDocument()
    })

    it('opens on hover, with its header, Run section and footer', () => {
        renderCell()
        fireEvent.mouseEnter(trigger())
        elapse()
        expect(isShown(card())).toBeTruthy()

        const header = within(card()).getByTestId('validation-run-cell-card-header')
        expect(header).toHaveTextContent('security-scan')
        expect(header).toHaveTextContent('Scans the image')
        expect(header).toHaveTextContent('Warning')
        expect(header).toHaveTextContent('1.2.3')

        const runSection = within(card()).getByTestId('validation-run-cell-card-run')
        expect(runSection).toHaveTextContent('Two flaky tests')
        expect(runSection).toHaveTextContent('Created on')
        expect(runSection).toHaveTextContent('by admin')
        expect(runSection).toHaveTextContent('Ran in')

        const footer = within(card()).getByTestId('validation-run-cell-card-footer')
        expect(footer).toHaveTextContent('Click to change the status')
        expect(within(footer).getByRole('link', {name: 'Run details'})).toHaveAttribute('href', '/validationRun/42')
    })

    it('opens on focus, and closes on Escape', () => {
        renderCell()
        fireEvent.focus(trigger())
        elapse()
        expect(isShown(card())).toBeTruthy()

        fireEvent.keyDown(trigger(), {key: 'Escape'})
        elapse()
        expect(isShown(card())).toBeFalsy()
    })

    it('closes on Escape when opened by the pointer, the focus being elsewhere', () => {
        renderCell()
        fireEvent.mouseEnter(trigger())
        elapse()
        expect(isShown(card())).toBeTruthy()

        fireEvent.keyDown(document.body, {key: 'Escape'})
        elapse()
        expect(isShown(card())).toBeFalsy()
    })

    it('shows no run time when the run took no time', () => {
        build.validations[0].validationRuns[0] = {...run, runInfo: {runTime: 0}}
        try {
            renderCell()
            fireEvent.mouseEnter(trigger())
            elapse()
            const runSection = within(card()).getByTestId('validation-run-cell-card-run')
            expect(runSection).not.toHaveTextContent(/Ran in|0$/)
        } finally {
            build.validations[0].validationRuns[0] = run
        }
    })

    it('steps aside while the quick transition is open, and stays closed after it', () => {
        renderCell()
        fireEvent.mouseEnter(trigger())
        elapse()
        expect(isShown(card())).toBeTruthy()

        fireEvent.click(trigger())
        elapse()
        expect(quickTransition()).toBeInTheDocument()
        expect(isShown(card())).toBeFalsy()

        // Closing the quick transition from the keyboard: the card does not come back by itself
        fireEvent.keyDown(trigger(), {key: 'Escape'})
        elapse()
        expect(isShown(card())).toBeFalsy()
    })

    it('opens the quick transition from the keyboard, the card stepping aside', () => {
        renderCell()
        fireEvent.focus(trigger())
        elapse()
        expect(isShown(card())).toBeTruthy()

        fireEvent.keyDown(trigger(), {key: 'Enter'})
        elapse()
        expect(quickTransition()).toBeInTheDocument()
        expect(isShown(card())).toBeFalsy()
    })
})

describe('the run history of a validation cell (#2278)', () => {

    const statusID = (id, passed = false) => ({id, name: id.charAt(0) + id.slice(1).toLowerCase(), passed})

    const latest = {...run, lastStatus: {...run.lastStatus, statusID: statusID('PASSED', true)}}

    const withCounts = (runStatusCounts, code) => {
        const saved = build.validations[0]
        build.validations[0] = {validationStamp, validationRuns: [latest], runStatusCounts}
        try {
            code()
        } finally {
            build.validations[0] = saved
        }
    }

    const historyRun = (id, status, time) => ({
        id,
        creation: {time},
        runInfo: {runTime: 30},
        lastStatus: {creation: {time}, description: null, statusID: status},
    })

    it('shows badges for the earlier warnings and failures, and says them', () => {
        withCounts([
            {statusID: statusID('PASSED', true), count: 18},
            {statusID: statusID('WARNING'), count: 4},
            {statusID: statusID('FAILED'), count: 2},
        ], () => {
            renderCell()
            expect(screen.getByTestId('validation-run-cell-badge-warning-1-10')).toHaveTextContent('4')
            expect(screen.getByTestId('validation-run-cell-badge-failed-1-10')).toHaveTextContent('2')
            expect(screen.getByRole('button', {name: 'security-scan — Passed, 4 earlier warnings, 2 earlier failures'}))
                .toBeInTheDocument()
        })
    })

    it('shows no badge without earlier runs ending differently', () => {
        withCounts([
            {statusID: statusID('PASSED', true), count: 1},
        ], () => {
            renderCell()
            expect(screen.queryByTestId('validation-run-cell-badge-warning-1-10')).not.toBeInTheDocument()
            expect(screen.queryByTestId('validation-run-cell-badge-failed-1-10')).not.toBeInTheDocument()
            expect(screen.getByRole('button', {name: 'security-scan — Passed'})).toBeInTheDocument()
        })
    })

    it('shows the History section with the counts, the bars and the schedule', () => {
        mockHistory = {
            runs: [
                historyRun(1, statusID('PASSED', true), '2026-12-01T10:00:00Z'),
                historyRun(2, statusID('WARNING'), '2026-12-01T10:15:00Z'),
                historyRun(3, statusID('FAILED'), '2026-12-01T10:30:00Z'),
                historyRun(42, statusID('PASSED', true), '2026-12-01T10:45:00Z'),
            ],
            totalSize: 4,
            schedule: {
                cron: '*/15 * * * *',
                timeZone: 'UTC',
                description: 'Every 15 minutes',
                nextExpectedRun: '2026-12-01T11:00:00Z',
            },
        }
        withCounts([
            {statusID: statusID('PASSED', true), count: 2},
            {statusID: statusID('WARNING'), count: 1},
            {statusID: statusID('FAILED'), count: 1},
        ], () => {
            renderCell()
            fireEvent.mouseEnter(screen.getByRole('button', {name: /security-scan/}))
            elapse()
            const history = within(card()).getByTestId('validation-run-cell-card-history')
            expect(within(history).getByTestId('validation-run-cell-card-history-schedule')).toHaveTextContent('Scheduled · Every 15 minutes')
            expect(history).toHaveTextContent('4 runs')
            expect(within(history).getByTestId('validation-run-cell-card-history-passed')).toHaveTextContent('2')
            expect(within(history).getByTestId('validation-run-cell-card-history-warning')).toHaveTextContent('1')
            expect(within(history).getByTestId('validation-run-cell-card-history-failed')).toHaveTextContent('1')
            expect(within(history).getByTestId('validation-run-cell-card-history-pass-rate')).toHaveTextContent('50%')
            const bars = within(history).getByTestId('validation-run-cell-card-history-bars')
            expect(within(bars).getAllByRole('link')).toHaveLength(4)
            expect(within(history).getByTestId('validation-run-cell-card-history-next-run')).toHaveTextContent('Next expected run')
            expect(within(history).getByRole('button', {name: 'All runs'})).toBeInTheDocument()
        })
    })

    it('has no History section for a single run of a stamp without schedule', () => {
        mockHistory = {
            runs: [historyRun(42, statusID('PASSED', true), '2026-12-01T10:45:00Z')],
            totalSize: 1,
            schedule: null,
        }
        renderCell()
        fireEvent.mouseEnter(trigger())
        elapse()
        expect(isShown(card())).toBeTruthy()
        expect(within(card()).queryByTestId('validation-run-cell-card-history')).not.toBeInTheDocument()
    })

    it('says when only the latest runs are drawn', () => {
        mockHistory = {
            runs: [
                historyRun(41, statusID('PASSED', true), '2026-12-01T10:30:00Z'),
                historyRun(42, statusID('PASSED', true), '2026-12-01T10:45:00Z'),
            ],
            totalSize: 250,
            schedule: null,
        }
        renderCell()
        fireEvent.mouseEnter(trigger())
        elapse()
        expect(within(card()).getByTestId('validation-run-cell-card-history')).toHaveTextContent('(last 2 of 250 shown)')
    })
})

describe('the run data of a validation cell (#2279)', () => {

    const FINDINGS = 'net.nemerosa.ontrack.extension.findings.validation.FindingsValidationDataType'
    const TESTS = 'net.nemerosa.ontrack.extension.general.validation.TestSummaryValidationDataType'

    const openCard = () => {
        renderCell()
        fireEvent.mouseEnter(trigger())
        elapse()
    }

    it('has no Run data section for a run without data', () => {
        openCard()
        expect(isShown(card())).toBeTruthy()
        expect(within(card()).queryByTestId('validation-run-cell-card-run-data')).not.toBeInTheDocument()
        expect(within(card()).getByRole('link', {name: /Run details/})).toHaveAttribute('href', '/validationRun/42')
    })

    it('shows the findings of a scan, and links to them in place of the run details', async () => {
        mockRunData = {
            descriptor: {id: FINDINGS},
            data: {levels: {CRITICAL: 2, HIGH: 7, MEDIUM: 18, LOW: 15}, unknown: 0, accepted: 0, kind: 'IMAGE'},
        }
        openCard()
        const section = within(card()).getByTestId('validation-run-cell-card-run-data')
        expect(await within(section).findByText('Image scan · 42 findings')).toBeInTheDocument()
        expect(within(card()).getByRole('link', {name: /View 42 findings/})).toHaveAttribute('href', '/validationRun/42')
        expect(within(card()).queryByRole('link', {name: /Run details/})).not.toBeInTheDocument()
    })

    it('shows the data of any other type, a passed run included, and keeps the run details', async () => {
        mockRunData = {descriptor: {id: TESTS}, data: {passed: 412, skipped: 0, failed: 0, total: 412}}
        openCard()
        const section = within(card()).getByTestId('validation-run-cell-card-run-data')
        expect(await within(section).findByText('Tests · 412')).toBeInTheDocument()
        expect(within(card()).getByRole('link', {name: /Run details/})).toBeInTheDocument()
    })
})
