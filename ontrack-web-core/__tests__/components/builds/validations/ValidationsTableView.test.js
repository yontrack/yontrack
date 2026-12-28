import "@testing-library/jest-dom"
import {render, screen} from "@testing-library/react"
import ValidationsTableView from "@components/builds/validations/ValidationsTableView"

const mockUseQuery = jest.fn()

jest.mock("../../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
}))
jest.mock("../../../../components/validationRuns/ValidationRunTable", () => ({
    __esModule: true,
    default: () => <div data-testid="run-table"/>,
}))

const emptyPage = {validationRuns: [], pagination: {current: 1, pageSize: 10, total: 0}}

beforeEach(() => {
    mockUseQuery.mockReset()
    mockUseQuery.mockReturnValue({data: emptyPage, loading: false, finished: true})
})

const runsVariables = () => mockUseQuery.mock.calls
    .map(call => call[1].variables)
    .filter(variables => variables.buildId)
    .at(-1)

const renderTable = (props) => render(<ValidationsTableView
    build={{id: 10, branch: {id: 1}}}
    selected={[]}
    page={1}
    onPageChange={jest.fn()}
    reloadCount={0}
    {...props}
/>)

describe('ValidationsTableView', () => {

    it('passes the stamp filter and the selected statuses to the query of the runs', () => {
        renderTable({selected: ['FAILED', 'NOT_RUN'], stampFilter: 'unit', sortingMode: 'NAME'})
        expect(runsVariables()).toMatchObject({
            statuses: ['FAILED'],
            validationStampFilter: 'unit',
            validationStamp: null,
            sortingMode: 'NAME',
            offset: 0,
        })
    })

    it('has no stamp filter when blank', () => {
        renderTable({stampFilter: null})
        expect(runsVariables().validationStampFilter).toBeNull()
        expect(screen.queryByTestId('build-validations-table-no-match')).not.toBeInTheDocument()
    })

    it('says that nothing matches the stamp filter', () => {
        renderTable({stampFilter: 'xyz'})
        expect(screen.getByTestId('build-validations-table-no-match')).toHaveTextContent('No validation matches “xyz”')
    })
})
