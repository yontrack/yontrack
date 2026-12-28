import "@testing-library/jest-dom"
import {fireEvent, render, screen} from "@testing-library/react"
import ValidationsGroupedView from "@components/builds/validations/ValidationsGroupedView"

// The groups load their content themselves: stubs telling which content is mounted
jest.mock("../../../../components/builds/validations/ValidationStatusGroupRuns", () => ({
    __esModule: true,
    default: ({statusId, stampFilter}) => <div data-testid={`runs-${statusId}`} data-stamp-filter={stampFilter}/>,
}))
jest.mock("../../../../components/builds/validations/ValidationNotRunStamps", () => ({
    __esModule: true,
    default: ({stampFilter}) => <div data-testid="not-run-stamps" data-stamp-filter={stampFilter}/>,
}))

const summary = {
    statuses: [
        {statusID: {id: 'PASSED', name: 'Passed', passed: true}, count: 9},
        {statusID: {id: 'RUNNING', name: 'Running', passed: null}, count: 1},
        {statusID: {id: 'FAILED', name: 'Failed', passed: false}, count: 2},
    ],
    notRunCount: 1,
}

const renderView = (selected = [], s = summary, stampFilter = null) =>
    render(<ValidationsGroupedView build={{id: 1}} summary={s} selected={selected} stampFilter={stampFilter} reloadCount={0}/>)

const groupKeys = () => screen.getAllByTestId(/^build-validations-group-[A-Z_]+$/)
    .map(it => it.getAttribute('data-testid').replace('build-validations-group-', ''))

describe('ValidationsGroupedView', () => {

    it('shows the failures first, the passed runs last, then the stamps without a run', () => {
        renderView()
        expect(groupKeys()).toEqual(['FAILED', 'RUNNING', 'PASSED', 'NOT_RUN'])
        expect(screen.getByTestId('build-validations-group-FAILED')).toHaveTextContent('Failed2')
    })

    it('loads the runs of the expanded groups only, the passed ones being collapsed', () => {
        renderView()
        expect(screen.getByTestId('runs-FAILED')).toBeInTheDocument()
        expect(screen.getByTestId('runs-RUNNING')).toBeInTheDocument()
        expect(screen.getByTestId('not-run-stamps')).toBeInTheDocument()
        expect(screen.queryByTestId('runs-PASSED')).not.toBeInTheDocument()
        const toggle = screen.getByTestId('build-validations-group-PASSED-toggle')
        expect(toggle).toHaveAttribute('aria-expanded', 'false')
        fireEvent.click(toggle)
        expect(toggle).toHaveAttribute('aria-expanded', 'true')
        expect(screen.getByTestId('runs-PASSED')).toBeInTheDocument()
    })

    it('shows only the groups of the selected statuses', () => {
        renderView(['PASSED', 'NOT_RUN'])
        expect(groupKeys()).toEqual(['PASSED', 'NOT_RUN'])
    })

    it('has no Not run group when every stamp has a run', () => {
        renderView([], {...summary, notRunCount: 0})
        expect(groupKeys()).toEqual(['FAILED', 'RUNNING', 'PASSED'])
    })

    it('says so when no group matches the selection', () => {
        renderView(['WARNING'])
        expect(screen.getByTestId('build-validations-empty')).toHaveTextContent('No validation with the selected statuses.')
    })

    it('passes the stamp filter to every group', () => {
        renderView([], summary, 'unit')
        expect(screen.getByTestId('runs-FAILED')).toHaveAttribute('data-stamp-filter', 'unit')
        expect(screen.getByTestId('not-run-stamps')).toHaveAttribute('data-stamp-filter', 'unit')
    })

    it('says that nothing matches the stamp filter', () => {
        renderView([], {statuses: [], notRunCount: 0}, 'xyz')
        expect(screen.getByTestId('build-validations-empty')).toHaveTextContent('No validation matches \u201cxyz\u201d')
    })
})
