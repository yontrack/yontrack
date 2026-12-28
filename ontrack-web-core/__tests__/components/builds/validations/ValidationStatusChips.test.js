import "@testing-library/jest-dom"
import {fireEvent, render, screen} from "@testing-library/react"
import ValidationStatusChips from "@components/builds/validations/ValidationStatusChips"

const summary = {
    statuses: [
        {statusID: {id: 'PASSED', name: 'Passed', passed: true}, count: 9},
        {statusID: {id: 'FAILED', name: 'Failed', passed: false}, count: 2},
    ],
    notRunCount: 3,
}

const renderChips = (selected = []) => {
    const onChange = jest.fn()
    render(<ValidationStatusChips summary={summary} selected={selected} onChange={onChange}/>)
    return onChange
}

describe('ValidationStatusChips', () => {

    it('shows All, a chip per status with its count, failures first, and Not run', () => {
        renderChips()
        const buttons = screen.getAllByRole('button')
        expect(buttons.map(it => it.textContent)).toEqual(['All', 'Failed2', 'Passed9', 'Not run3'])
        expect(screen.getByTestId('build-validations-filter-FAILED')).toHaveTextContent('Failed2')
        expect(screen.getByTestId('build-validations-filter-NOT_RUN')).toHaveTextContent('Not run3')
    })

    it('presses All only when nothing is selected', () => {
        renderChips()
        expect(screen.getByRole('button', {name: 'All'})).toHaveAttribute('aria-pressed', 'true')
        expect(screen.getByTestId('build-validations-filter-FAILED')).toHaveAttribute('aria-pressed', 'false')
    })

    it('turns a chip on', () => {
        const onChange = renderChips()
        fireEvent.click(screen.getByTestId('build-validations-filter-FAILED'))
        expect(onChange).toHaveBeenCalledWith(['FAILED'])
    })

    it('combines chips', () => {
        const onChange = renderChips(['FAILED'])
        expect(screen.getByTestId('build-validations-filter-FAILED')).toHaveAttribute('aria-pressed', 'true')
        expect(screen.getByRole('button', {name: 'All'})).toHaveAttribute('aria-pressed', 'false')
        fireEvent.click(screen.getByTestId('build-validations-filter-NOT_RUN'))
        expect(onChange).toHaveBeenCalledWith(['FAILED', 'NOT_RUN'])
    })

    it('turns a chip off', () => {
        const onChange = renderChips(['FAILED', 'PASSED'])
        fireEvent.click(screen.getByTestId('build-validations-filter-FAILED'))
        expect(onChange).toHaveBeenCalledWith(['PASSED'])
    })

    it('resets with All', () => {
        const onChange = renderChips(['FAILED', 'NOT_RUN'])
        fireEvent.click(screen.getByRole('button', {name: 'All'}))
        expect(onChange).toHaveBeenCalledWith([])
    })

    it('has no Not run chip when every stamp has a run', () => {
        render(<ValidationStatusChips summary={{...summary, notRunCount: 0}} selected={[]} onChange={jest.fn()}/>)
        expect(screen.queryByTestId('build-validations-filter-NOT_RUN')).not.toBeInTheDocument()
    })
})
