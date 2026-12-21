import "@testing-library/jest-dom"
import {render, screen, within} from "@testing-library/react"
import ProjectSecuritySection, {gqlProjectFindingsSummary} from "@components/extension/findings/project/ProjectSecuritySection"

// antd's Table asks for the media queries of its responsive columns, which jsdom does not answer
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

const mockUseQuery = jest.fn()

jest.mock("../../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
}))

const counts = (critical, high, medium, low, unknown) => [
    {severity: 'CRITICAL', count: critical},
    {severity: 'HIGH', count: high},
    {severity: 'MEDIUM', count: medium},
    {severity: 'LOW', count: low},
    {severity: 'UNKNOWN', count: unknown},
]

const summary = {
    open: counts(1, 2, 0, 1, 0),
    openCount: 4,
    acceptedCount: 1,
    resolvedCount: 3,
    scanners: ['trivy'],
    branches: [
        {branch: {id: 10, name: 'main'}, open: counts(1, 1, 0, 0, 0), openCount: 2, counting: true},
        {branch: {id: 11, name: 'release/1.0'}, open: counts(0, 2, 0, 1, 0), openCount: 3, counting: true},
        {branch: {id: 12, name: 'feature'}, open: counts(0, 0, 0, 0, 0), openCount: 0, counting: true},
    ],
}

const project = (authorized = true) => ({
    id: 7,
    name: 'yontrack',
    authorizations: [{name: 'findings', action: 'view', authorized}],
})

const renderSection = ({data = summary, authorized = true} = {}) => {
    mockUseQuery.mockReturnValue({data, loading: false, finished: true, error: null})
    return render(<ProjectSecuritySection project={project(authorized)}/>)
}

beforeEach(() => {
    mockUseQuery.mockReset()
})

describe('Security section of the project page', () => {

    it('is titled Security and links to all the findings', () => {
        renderSection()
        expect(screen.getByText('Security')).toBeInTheDocument()
        expect(screen.getByRole('link', {name: 'All findings'}))
            .toHaveAttribute('href', '/extension/findings/project/7')
    })

    it('counts the open findings by severity as severity tags, each count linking to them', () => {
        renderSection()
        expect(screen.getByTestId('security-open-CRITICAL')).toHaveTextContent('Critical 1')
        expect(screen.getByTestId('security-open-HIGH')).toHaveTextContent('High 2')
        expect(screen.getByTestId('security-open-HIGH').closest('a'))
            .toHaveAttribute('href', '/extension/findings/project/7?severity=HIGH&state=OPEN')
        // No link to an empty list
        expect(screen.getByTestId('security-open-MEDIUM')).toHaveTextContent('Medium 0')
        expect(screen.getByTestId('security-open-MEDIUM').closest('a')).toBeNull()
        expect(screen.getByTestId('security-accepted'))
            .toHaveAttribute('href', '/extension/findings/project/7?state=ACCEPTED')
        expect(screen.getByTestId('security-resolved'))
            .toHaveAttribute('href', '/extension/findings/project/7?state=RESOLVED')
    })

    it('shows the exposure per branch, leaving out the branches with no open finding', () => {
        renderSection()
        const table = screen.getByTestId('security-branches')
        expect(within(table).getByRole('link', {name: 'main'}))
            .toHaveAttribute('href', '/extension/findings/project/7?state=OPEN&branch=main')
        expect(screen.getByTestId('security-branch-release/1.0-HIGH')).toHaveTextContent('H 2')
        expect(screen.getByTestId('security-branch-release/1.0-HIGH').closest('a'))
            .toHaveAttribute('href', '/extension/findings/project/7?severity=HIGH&state=OPEN&branch=release%2F1.0')
        expect(screen.getByTestId('security-branch-release/1.0-total')).toHaveTextContent('3')
        expect(within(table).queryByText('feature')).not.toBeInTheDocument()
    })

    it('asks whether each branch counts for the project', () => {
        expect(gqlProjectFindingsSummary).toMatch(/branches\s*{[\s\S]*counting/)
    })

    it('lists the branches outside the branch model after the ones which count, marked as not counted in the totals', () => {
        renderSection({
            data: {
                ...summary,
                open: counts(0, 2, 0, 1, 0),
                openCount: 3,
                branches: [
                    // As the server sorts them: the most exposed first, whether they count or not
                    {branch: {id: 20, name: 'ci-feature'}, open: counts(6, 9, 0, 0, 0), openCount: 15, counting: false},
                    {branch: {id: 11, name: 'release/1.0'}, open: counts(0, 2, 0, 1, 0), openCount: 3, counting: true},
                    {branch: {id: 21, name: 'test-feature'}, open: counts(6, 0, 0, 0, 0), openCount: 6, counting: false},
                    {branch: {id: 10, name: 'main'}, open: counts(0, 1, 0, 0, 0), openCount: 1, counting: true},
                ],
            }
        })
        const table = screen.getByTestId('security-branches')
        const marker = within(table).getByTestId('security-branches-not-counting')
        expect(marker).toHaveTextContent('Outside the branch model, not counted in the totals')
        const rows = within(table).getAllByRole('row').map(row => row.textContent)
        const at = text => rows.findIndex(it => it.includes(text))
        // Counting branches first, in the order of the server
        expect(at('release/1.0')).toBeLessThan(at('main'))
        expect(at('main')).toBeLessThan(at('Outside the branch model'))
        expect(at('Outside the branch model')).toBeLessThan(at('ci-feature'))
        expect(at('ci-feature')).toBeLessThan(at('test-feature'))
        // Their counts still link to their findings
        expect(screen.getByTestId('security-branch-ci-feature-CRITICAL')).toHaveTextContent('C 6')
        expect(screen.getByTestId('security-branch-ci-feature-CRITICAL').closest('a'))
            .toHaveAttribute('href', '/extension/findings/project/7?severity=CRITICAL&state=OPEN&branch=ci-feature')
        expect(within(table).getByRole('link', {name: 'ci-feature'}).closest('tr'))
            .toHaveAttribute('data-counting', 'false')
        expect(within(table).getByRole('link', {name: 'main'}).closest('tr'))
            .toHaveAttribute('data-counting', 'true')
    })

    it('never counts a branch of the branch model above the totals of the project', () => {
        const data = {
            ...summary,
            branches: [
                ...summary.branches,
                {branch: {id: 20, name: 'ci-feature'}, open: counts(6, 9, 0, 0, 0), openCount: 15, counting: false},
            ],
        }
        renderSection({data})
        const total = severity => data.open.find(it => it.severity === severity).count
        data.branches.filter(it => it.counting && it.openCount > 0).forEach(({branch, open}) => {
            open.forEach(({severity, count}) => {
                expect(count).toBeLessThanOrEqual(total(severity))
                expect(screen.getByTestId(`security-branch-${branch.name}-${severity}`)).toHaveTextContent(`${count}`)
            })
        })
    })

    it('lists the branches outside the branch model when every finding is exposed on them only', () => {
        renderSection({
            data: {
                open: counts(0, 0, 0, 0, 0),
                openCount: 0,
                acceptedCount: 0,
                resolvedCount: 0,
                scanners: ['trivy'],
                branches: [
                    {branch: {id: 20, name: 'ci-feature'}, open: counts(6, 0, 0, 0, 0), openCount: 6, counting: false},
                ],
            }
        })
        expect(screen.queryByText('No security finding has been reported for this project')).not.toBeInTheDocument()
        expect(screen.getByTestId('security-open-CRITICAL')).toHaveTextContent('Critical 0')
        expect(screen.getByTestId('security-branches-not-counting')).toBeInTheDocument()
        expect(screen.getByTestId('security-branch-ci-feature-CRITICAL')).toHaveTextContent('C 6')
    })

    it('has no marker when every branch counts', () => {
        renderSection()
        expect(screen.queryByTestId('security-branches-not-counting')).not.toBeInTheDocument()
    })

    it('says when no finding is open on any branch', () => {
        renderSection({
            data: {
                ...summary,
                open: counts(0, 0, 0, 0, 0),
                openCount: 0,
                branches: [{branch: {id: 12, name: 'feature'}, open: counts(0, 0, 0, 0, 0), openCount: 0}],
            }
        })
        expect(screen.getByText('No finding is open on any branch.')).toBeInTheDocument()
        expect(screen.queryByTestId('security-branches')).not.toBeInTheDocument()
    })

    it('says when the project has no finding at all', () => {
        renderSection({
            data: {
                open: counts(0, 0, 0, 0, 0),
                openCount: 0,
                acceptedCount: 0,
                resolvedCount: 0,
                scanners: [],
                branches: [],
            }
        })
        expect(screen.getByText('No security finding has been reported for this project')).toBeInTheDocument()
    })

    it('is hidden from a user who cannot see the findings, and asks nothing of the server', () => {
        const {container} = renderSection({authorized: false})
        expect(container).toBeEmptyDOMElement()
        expect(mockUseQuery).toHaveBeenCalledWith(
            expect.anything(),
            expect.objectContaining({condition: false}),
        )
    })

    it('is hidden when the authorizations say nothing of the findings', () => {
        mockUseQuery.mockReturnValue({data: null, loading: false, finished: false, error: null})
        const {container} = render(<ProjectSecuritySection project={{id: 7, authorizations: []}}/>)
        expect(container).toBeEmptyDOMElement()
    })
})
