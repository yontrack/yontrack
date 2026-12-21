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

jest.mock("../../../components/services/GraphQL", () => ({
    useQuery: (query, {initialData = null, condition = true} = {}) => ({
        data: initialData,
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
