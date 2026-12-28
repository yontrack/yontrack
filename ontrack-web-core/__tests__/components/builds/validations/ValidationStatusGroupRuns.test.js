import "@testing-library/jest-dom"
import {fireEvent, render, screen} from "@testing-library/react"
import ValidationStatusGroupRuns from "@components/builds/validations/ValidationStatusGroupRuns"
import ValidationNotRunStamps from "@components/builds/validations/ValidationNotRunStamps"

const mockUseQuery = jest.fn()

jest.mock("../../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
}))

const run = (id) => ({
    id,
    key: id,
    runOrder: 1,
    runInfo: null,
    data: null,
    lastStatus: {
        creation: {time: '2026-12-26T15:20:00Z', user: 'ci-runner'},
        description: id === 1 ? 'Some failures' : null,
        annotatedDescription: id === 1 ? 'Some failures' : null,
        statusID: {id: 'FAILED', name: 'Failed'},
    },
    validationStamp: {id: 100 + id, name: `stamp-${id}`, image: false, dataType: null},
})

beforeEach(() => mockUseQuery.mockReset())

describe('ValidationStatusGroupRuns', () => {

    it('lists the runs with their status, under the test id of the table', () => {
        mockUseQuery.mockReturnValue({data: {runs: [run(1), run(2)], total: 2}, loading: false, finished: true})
        render(<ValidationStatusGroupRuns build={{id: 10}} statusId="FAILED" reloadCount={0}/>)
        expect(screen.getAllByRole('listitem')).toHaveLength(2)
        expect(screen.getByTestId('validation-run-table-status-1')).toHaveTextContent('Failed')
        expect(screen.getByTestId('build-validation-run-1')).toHaveTextContent('Some failures')
        expect(screen.queryByTestId('build-validations-group-FAILED-more')).not.toBeInTheDocument()
        expect(mockUseQuery.mock.calls[0][1].variables).toEqual({buildId: 10, size: 10, statuses: ['FAILED'], validationStampFilter: null})
    })

    it('loads more runs', () => {
        mockUseQuery.mockReturnValue({data: {runs: [run(1)], total: 12}, loading: false, finished: true})
        render(<ValidationStatusGroupRuns build={{id: 10}} statusId="FAILED" reloadCount={0}/>)
        const more = screen.getByTestId('build-validations-group-FAILED-more')
        expect(more).toHaveTextContent('Load more (11 left)')
        fireEvent.click(more)
        expect(mockUseQuery.mock.calls.at(-1)[1].variables.size).toBe(20)
    })
})

describe('ValidationStatusGroupRuns with a stamp filter', () => {

    it('passes the stamp filter, trimmed, to the query', () => {
        mockUseQuery.mockReturnValue({data: {runs: [], total: 0}, loading: false, finished: true})
        render(<ValidationStatusGroupRuns build={{id: 10}} statusId="FAILED" stampFilter=" Unit " reloadCount={0}/>)
        expect(mockUseQuery.mock.calls[0][1].variables.validationStampFilter).toBe('Unit')
    })
})

const withStamps = () => mockUseQuery.mockImplementation((query, {dataFn}) => ({
            data: dataFn({
                build: {
                    validations: [
                        {validationStamp: {id: 1, name: 'build'}, runStatusCounts: [{count: 1}]},
                        {validationStamp: {id: 2, name: 'dast-scan'}, runStatusCounts: []},
                        {validationStamp: {id: 3, name: 'Unit-Tests'}, runStatusCounts: []},
                    ],
                },
            }),
            loading: false,
            finished: true,
        }))

describe('ValidationNotRunStamps', () => {

    it('lists the stamps without any run on the build', () => {
        withStamps()
        render(<ValidationNotRunStamps build={{id: 10}} reloadCount={0}/>)
        expect(screen.getAllByRole('listitem')).toHaveLength(2)
        expect(screen.getByTestId('build-validation-not-run-2')).toHaveTextContent('dast-scan')
    })

    it('keeps the stamps whose name contains the stamp filter, whatever the case', () => {
        withStamps()
        render(<ValidationNotRunStamps build={{id: 10}} stampFilter="unit-t" reloadCount={0}/>)
        expect(screen.getAllByRole('listitem')).toHaveLength(1)
        expect(screen.getByTestId('build-validation-not-run-3')).toHaveTextContent('Unit-Tests')
    })

    it('lists them all for a blank filter', () => {
        withStamps()
        render(<ValidationNotRunStamps build={{id: 10}} stampFilter="   " reloadCount={0}/>)
        expect(screen.getAllByRole('listitem')).toHaveLength(2)
    })
})
