import "@testing-library/jest-dom"
import {act, fireEvent, render, screen, within} from "@testing-library/react"
import BuildContentValidations from "@components/builds/BuildContentValidations"
import {getLocalBuildValidationsView, setLocalBuildValidationsView} from "@components/storage/local"

const mockUseQuery = jest.fn()

jest.mock("../../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
}))
jest.mock("../../../../components/storage/local", () => ({
    getLocalBuildValidationsView: jest.fn(),
    setLocalBuildValidationsView: jest.fn(),
}))
jest.mock("../../../../components/builds/BuildValidateAction", () => ({
    __esModule: true,
    default: ({children}) => <div>{children}</div>,
}))
jest.mock("../../../../components/builds/validations/ValidationsGroupedView", () => ({
    __esModule: true,
    default: ({selected, stampFilter}) => <div data-testid="grouped" data-stamp-filter={stampFilter ?? ''}>{selected.join(',')}</div>,
}))
jest.mock("../../../../components/builds/validations/ValidationsStampView", () => ({
    __esModule: true,
    default: ({selected, stampFilter}) => <div data-testid="stamp" data-stamp-filter={stampFilter ?? ''}>{selected.join(',')}</div>,
}))
jest.mock("../../../../components/builds/validations/ValidationsTableView", () => ({
    __esModule: true,
    default: ({selected, stampFilter, sortingMode, page}) => <div
        data-testid="table"
        data-stamp-filter={stampFilter ?? ''}
        data-sorting-mode={sortingMode}
        data-page={page}
    >{selected.join(',')}</div>,
}))

const summary = {
    statuses: [
        {statusID: {id: 'PASSED', name: 'Passed', passed: true}, count: 9},
        {statusID: {id: 'FAILED', name: 'Failed', passed: false}, count: 2},
    ],
    notRunCount: 1,
}

const build = {id: 10, branch: {id: 1}, authorizations: []}

beforeEach(() => {
    mockUseQuery.mockReset()
    mockUseQuery.mockReturnValue({data: summary, loading: false, finished: true})
    getLocalBuildValidationsView.mockReset()
    setLocalBuildValidationsView.mockReset()
})

describe('BuildContentValidations', () => {

    it('is the Validations section, counting the runs, in the grouped view by default', () => {
        render(<BuildContentValidations build={build}/>)
        expect(screen.getByTestId('validations')).toHaveTextContent('Validations')
        expect(screen.getByTestId('validations-count')).toHaveTextContent('11')
        expect(screen.getByTestId('grouped')).toBeInTheDocument()
        expect(screen.queryByTestId('table')).not.toBeInTheDocument()
    })

    it('filters the grouped view and the table view with the same chips', () => {
        render(<BuildContentValidations build={build}/>)
        fireEvent.click(screen.getByTestId('build-validations-filter-FAILED'))
        fireEvent.click(screen.getByTestId('build-validations-filter-NOT_RUN'))
        expect(screen.getByTestId('grouped')).toHaveTextContent('FAILED,NOT_RUN')
        fireEvent.click(screen.getByText('Table'))
        expect(screen.getByTestId('table')).toHaveTextContent('FAILED,NOT_RUN')
        fireEvent.click(screen.getByRole('button', {name: 'All'}))
        expect(screen.getByTestId('table')).toBeEmptyDOMElement()
    })

    it('remembers the view in the browser', () => {
        render(<BuildContentValidations build={build}/>)
        fireEvent.click(screen.getByText('Table'))
        expect(setLocalBuildValidationsView).toHaveBeenCalledWith('TABLE')
    })

    it('offers the views by status, by stamp and as a table, in this order', () => {
        render(<BuildContentValidations build={build}/>)
        const view = screen.getByTestId('build-validations-view')
        expect(view).toHaveTextContent(/^By statusBy stampTable$/)
    })

    it('filters the by stamp view with the same chips, and remembers it', () => {
        render(<BuildContentValidations build={build}/>)
        fireEvent.click(screen.getByTestId('build-validations-filter-FAILED'))
        fireEvent.click(screen.getByText('By stamp'))
        expect(setLocalBuildValidationsView).toHaveBeenCalledWith('STAMP')
        expect(screen.getByTestId('stamp')).toHaveTextContent('FAILED')
        expect(screen.queryByTestId('grouped')).not.toBeInTheDocument()
        expect(screen.queryByTestId('build-validations-sort')).not.toBeInTheDocument()
    })

    it('opens on the by stamp view when this browser last chose it', () => {
        getLocalBuildValidationsView.mockReturnValue('STAMP')
        render(<BuildContentValidations build={build}/>)
        expect(screen.getByTestId('stamp')).toBeInTheDocument()
    })

    it('opens on the view this browser last chose', () => {
        getLocalBuildValidationsView.mockReturnValue('TABLE')
        render(<BuildContentValidations build={build}/>)
        expect(screen.getByTestId('table')).toBeInTheDocument()
    })

    it('offers Validate only when authorized', () => {
        const {unmount} = render(<BuildContentValidations build={build}/>)
        expect(screen.queryByRole('button', {name: 'Validate'})).not.toBeInTheDocument()
        unmount()
        render(<BuildContentValidations build={{
            ...build,
            authorizations: [{name: 'build', action: 'validate', authorized: true}],
        }}/>)
        expect(screen.getByRole('button', {name: 'Validate'})).toBeInTheDocument()
    })

    it('puts every filter in the head of the section, the sort in the table view only', () => {
        render(<BuildContentValidations build={build}/>)
        const head = screen.getByTestId('validations').querySelector('header')
        expect(within(head).getByTestId('build-validations-filters')).toBeInTheDocument()
        expect(within(head).getByTestId('build-validations-stamp-filter')).toBeInTheDocument()
        expect(within(head).getByTestId('build-validations-view')).toBeInTheDocument()
        expect(screen.queryByTestId('build-validations-sort')).not.toBeInTheDocument()
        fireEvent.click(screen.getByText('Table'))
        expect(within(head).getByTestId('build-validations-sort')).toHaveTextContent('From the newest')
        expect(screen.getByTestId('table')).toHaveAttribute('data-sorting-mode', 'ID')
    })

    it('hides the filters with the section', () => {
        render(<BuildContentValidations build={build}/>)
        fireEvent.click(screen.getByTestId('validations-toggle'))
        expect(screen.queryByTestId('build-validations-filters')).not.toBeInTheDocument()
        expect(screen.queryByTestId('build-validations-stamp-filter')).not.toBeInTheDocument()
    })
})

describe('stamp filter of the Validations section', () => {

    beforeEach(() => jest.useFakeTimers())
    afterEach(() => jest.useRealTimers())

    const type = (text) => fireEvent.change(
        within(screen.getByTestId('build-validations-stamp-filter').closest('.ant-input-affix-wrapper') ?? document.body)
            .getByRole('textbox'),
        {target: {value: text}},
    )
    const lastSummaryFilter = () => mockUseQuery.mock.calls.at(-1)[1].variables.validationStampFilter

    it('filters the summary and the grouped view once typing has paused', () => {
        render(<BuildContentValidations build={build}/>)
        expect(lastSummaryFilter()).toBeNull()
        type('  Unit ')
        act(() => jest.advanceTimersByTime(100))
        expect(lastSummaryFilter()).toBeNull()
        expect(screen.getByTestId('grouped')).toHaveAttribute('data-stamp-filter', '')
        act(() => jest.advanceTimersByTime(300))
        expect(lastSummaryFilter()).toBe('Unit')
        expect(screen.getByTestId('grouped')).toHaveAttribute('data-stamp-filter', 'Unit')
    })

    it('filters the table view, back on its first page', () => {
        getLocalBuildValidationsView.mockReturnValue('TABLE')
        render(<BuildContentValidations build={build}/>)
        type('lint')
        act(() => jest.advanceTimersByTime(300))
        expect(screen.getByTestId('table')).toHaveAttribute('data-stamp-filter', 'lint')
        expect(screen.getByTestId('table')).toHaveAttribute('data-page', '1')
    })

    it('is not reset by All', () => {
        render(<BuildContentValidations build={build}/>)
        type('lint')
        act(() => jest.advanceTimersByTime(300))
        fireEvent.click(screen.getByTestId('build-validations-filter-FAILED'))
        fireEvent.click(screen.getByRole('button', {name: 'All'}))
        expect(screen.getByTestId('grouped')).toHaveAttribute('data-stamp-filter', 'lint')
    })

    it('is cleared', () => {
        render(<BuildContentValidations build={build}/>)
        type('lint')
        act(() => jest.advanceTimersByTime(300))
        fireEvent.click(document.querySelector('.ant-input-clear-icon'))
        act(() => jest.advanceTimersByTime(300))
        expect(lastSummaryFilter()).toBeNull()
        expect(screen.getByTestId('grouped')).toHaveAttribute('data-stamp-filter', '')
    })
})
