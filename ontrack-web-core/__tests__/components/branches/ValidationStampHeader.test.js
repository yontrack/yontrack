import "@testing-library/jest-dom"
import {render, screen} from "@testing-library/react"
import ValidationStampHeader from "@components/branches/ValidationStampHeader"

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
 * Header of the column of a validation stamp which only runs on a schedule, on the latest build (#2284).
 */
describe('the header of a validation stamp column', () => {

    const stamp = {id: 10, name: 'NIGHTLY', image: false, description: 'Nightly perf tests'}

    it('has a clock badge when the stamp only runs on the latest build', () => {
        render(<ValidationStampHeader validationStamp={{
            ...stamp,
            validationSchedule: {runsOn: 'LATEST_BUILD', description: 'Every day at 02:00 (Europe/Brussels)', timeZone: 'Europe/Brussels'},
        }}/>)
        expect(screen.getByRole('img', {name: 'NIGHTLY: Runs on a schedule on the latest build: Every day at 02:00 (Europe/Brussels)'}))
            .toHaveAttribute('data-testid', 'validation-stamp-scheduled-badge-10')
    })

    it('has no badge for a continuous stamp', () => {
        render(<ValidationStampHeader validationStamp={{
            ...stamp,
            validationSchedule: {runsOn: 'SAME_BUILD', description: 'Every 15 minutes', timeZone: 'UTC'},
        }}/>)
        expect(screen.queryByTestId('validation-stamp-scheduled-badge-10')).not.toBeInTheDocument()
    })

    it('has no badge without a schedule', () => {
        render(<ValidationStampHeader validationStamp={stamp}/>)
        expect(screen.queryByTestId('validation-stamp-scheduled-badge-10')).not.toBeInTheDocument()
    })
})
