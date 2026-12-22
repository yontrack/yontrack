import "@testing-library/jest-dom"
import {fireEvent, render, screen} from "@testing-library/react"
import RangeSelector from "@components/common/RangeSelector"

const selection = (selected = []) => ({
    isSelected: jest.fn(x => selected.includes(x)),
    select: jest.fn(),
})

describe('RangeSelector', () => {

    test('is a checkbox named by its title, with its state', () => {
        render(<RangeSelector id={1} title="Boundary" rangeSelection={selection([1])}/>)
        expect(screen.getByRole('checkbox', {name: "Boundary"})).toHaveAttribute('aria-checked', 'true')
    })

    test('is unchecked when not selected', () => {
        render(<RangeSelector id={1} title="Boundary" rangeSelection={selection()}/>)
        expect(screen.getByRole('checkbox', {name: "Boundary"})).toHaveAttribute('aria-checked', 'false')
    })

    test('is focusable', () => {
        render(<RangeSelector id={1} title="Boundary" rangeSelection={selection()}/>)
        expect(screen.getByRole('checkbox')).toHaveAttribute('tabindex', '0')
    })

    test.each([' ', 'Enter'])('"%s" toggles it', (key) => {
        const rangeSelection = selection()
        render(<RangeSelector id={1} title="Boundary" rangeSelection={rangeSelection}/>)
        fireEvent.keyDown(screen.getByRole('checkbox'), {key})
        expect(rangeSelection.select).toHaveBeenCalledWith(1)
    })

    test('a click toggles it once', () => {
        const rangeSelection = selection()
        render(<RangeSelector id={1} title="Boundary" rangeSelection={rangeSelection}/>)
        fireEvent.click(document.getElementById('range-1'))
        expect(rangeSelection.select).toHaveBeenCalledTimes(1)
    })

})
