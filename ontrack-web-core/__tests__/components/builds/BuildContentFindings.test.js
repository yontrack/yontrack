import "@testing-library/jest-dom"
import {render, screen, within} from "@testing-library/react"
import BuildContentFindings from "@components/builds/BuildContentFindings"

const mockUseQuery = jest.fn()

jest.mock("../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
}))

const newFinding = (id, externalId, severity, stamps) => ({
    severity,
    finding: {id, externalId, location: `pkg:${externalId}`},
    observations: stamps.map((name, index) => ({
        validationRun: {id: id * 100 + index, validationStamp: {id: index, name}},
    })),
})

const withData = ({
                      newCount = 2,
                      previousBuild = {id: 40, name: '40', displayName: null},
                      hasPreviousScans = true,
                      newFindings = [],
                  } = {}) =>
    mockUseQuery.mockReturnValue({
        data: {
            id: 41,
            findingsSummary: {
                count: 5,
                bySeverity: [
                    {severity: 'CRITICAL', count: 1},
                    {severity: 'HIGH', count: 4},
                ],
                newCount,
                previousBuild,
                hasPreviousScans,
            },
            newFindings: {pageItems: newFindings},
        },
        loading: false,
        finished: true,
    })

beforeEach(() => {
    mockUseQuery.mockReset()
})

describe('Findings section of the build page', () => {

    it('is a section of the build page, titled Findings, with the count of findings in its head', () => {
        withData()
        render(<BuildContentFindings build={{id: 41}}/>)
        const section = screen.getByTestId('findings')
        expect(section.tagName).toBe('SECTION')
        expect(within(section).getByText('Findings', {exact: true})).toBeInTheDocument()
        expect(screen.getByTestId('findings-count')).toHaveTextContent('5')
        expect(screen.getByTestId('findings-toggle')).toHaveAttribute('aria-expanded', 'true')
    })

    it('gives the counts by severity, spelled out, linking to the filtered findings', () => {
        withData()
        render(<BuildContentFindings build={{id: 41}}/>)
        expect(screen.getByTestId('build-findings-count')).toHaveTextContent('5 findings')
        expect(screen.getByTestId('build-findings-count-CRITICAL')).toHaveTextContent('Critical 1')
        expect(screen.getByTestId('build-findings-count-HIGH')).toHaveTextContent('High 4')
        expect(screen.getByTestId('build-findings-count-LOW')).toHaveTextContent('Low 0')
        expect(screen.getByRole('link', {name: '4 high findings'}))
            .toHaveAttribute('href', '/extension/findings/build/41?severity=HIGH')
    })

    it('lists the new findings since the previous build, with their stamps', () => {
        withData({
            newFindings: [
                newFinding(1, 'CVE-A', 'CRITICAL', ['SECURITY.IMAGE', 'SECURITY.DEPS']),
                newFinding(2, 'CVE-B', 'HIGH', ['SECURITY.IMAGE']),
            ],
        })
        render(<BuildContentFindings build={{id: 41}}/>)
        expect(screen.getByTestId('build-findings-new-count')).toHaveTextContent('2 new since 40')
        const list = screen.getByTestId('build-findings-new')
        expect(within(list).getAllByRole('listitem')).toHaveLength(2)
        const first = screen.getByTestId('build-findings-new-1')
        expect(within(first).getByRole('link', {name: 'CVE-A'})).toHaveAttribute('href', '/extension/findings/finding/1')
        expect(within(first).getByText('pkg:CVE-A')).toBeInTheDocument()
        expect(within(first).getByRole('link', {name: 'SECURITY.DEPS'})).toHaveAttribute('href', '/validationRun/101')
        expect(screen.getByTestId('build-findings-all')).toHaveAttribute('href', '/extension/findings/build/41')
        expect(screen.getByTestId('build-findings-new-link')).toHaveTextContent('See the 2 new findings →')
        expect(screen.getByTestId('build-findings-new-link')).toHaveAttribute('href', '/extension/findings/build/41?newOnly=true')
    })

    it('says when there is no new finding', () => {
        withData({newCount: 0})
        render(<BuildContentFindings build={{id: 41}}/>)
        expect(screen.getByTestId('build-findings-new-count')).toHaveTextContent('No new finding since 40')
        expect(screen.queryByTestId('build-findings-new')).toBeNull()
        expect(screen.queryByTestId('build-findings-new-link')).toBeNull()
        expect(screen.getByTestId('build-findings-all')).toHaveTextContent('See all 5 →')
    })

    it('says the new findings are new since the previous scans when the stamps compared with different builds', () => {
        withData({newCount: 2, previousBuild: null, hasPreviousScans: true})
        render(<BuildContentFindings build={{id: 41}}/>)
        expect(screen.getByTestId('build-findings-new-count')).toHaveTextContent('2 new since the previous scans')
    })

    it('says when there is no earlier scan on the branch', () => {
        withData({newCount: 5, previousBuild: null, hasPreviousScans: false})
        render(<BuildContentFindings build={{id: 41}}/>)
        expect(screen.getByTestId('build-findings-new-count')).toHaveTextContent('5 new - no earlier scan on the branch')
    })
})
