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
 * The label of a build's row in the branch builds view (#2283, #2291): running, waiting or stuck, and what is pending.
 */

// History (#2278) and run data (#2279) loaded by the hover card, set by the tests which need them
let mockHistory = null
let mockRunData = null

import BuildExpectationLabel from "@components/branches/BuildExpectationLabel"

const build = (expectations) => ({
    id: 1,
    name: '1.2.3',
    validations: [
        {validationStamp: {id: 10, name: 'unit-tests'}},
        {validationStamp: {id: 11, name: 'e2e-tests'}},
    ],
    validationExpectations: expectations,
})

const inFlight = {validationStampId: 10, state: 'WAITING', elapsedMinutes: 23, requiredBy: ['SILVER'], historyRuns: 0, historyBuilds: 0}
const stuck = {validationStampId: 11, state: 'STUCK', elapsedMinutes: 130, requiredBy: [], historyRuns: 18, historyBuilds: 20}

beforeEach(() => {
    jest.useFakeTimers()
})

afterEach(() => {
    jest.useRealTimers()
})

describe('the row label of a build with expected validations', () => {

    it('is absent when nothing is expected', () => {
        render(<BuildExpectationLabel build={build([])}/>)
        expect(screen.queryByTestId('build-expectation-label-1')).not.toBeInTheDocument()
    })

    it('says waiting, timed from the creation of the build', () => {
        render(<BuildExpectationLabel build={build([inFlight])}/>)
        expect(screen.getByTestId('build-expectation-label-1')).toHaveTextContent('Waiting · 23 min')
    })

    it('says stuck when one is, and lists what is pending and why on hover', () => {
        render(<BuildExpectationLabel build={build([inFlight, stuck])}/>)
        const label = screen.getByTestId('build-expectation-label-1')
        expect(label).toHaveTextContent('Stuck · 2 h 10 min')
        fireEvent.mouseEnter(label)
        act(() => {
            jest.advanceTimersByTime(1000)
        })
        const list = screen.getByTestId('build-expectation-list-1')
        expect(list).toHaveTextContent('unit-tests')
        expect(list).toHaveTextContent('Waiting')
        expect(list).toHaveTextContent('Required by SILVER')
        expect(list).toHaveTextContent('e2e-tests')
        expect(list).toHaveTextContent('Stuck')
        expect(list).toHaveTextContent('Ran on 18 of the last 20 builds')
    })
})
