import "@testing-library/jest-dom"
import {render, screen, within} from "@testing-library/react"
import BuildFindingsTable from "@components/extension/findings/build/BuildFindingsTable"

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

const run = (id, name) => ({validationRun: {id, validationStamp: {id: id * 10, name}}})

const row = (id, externalId, severity, extra = {}) => ({
    severity,
    rawSeverity: severity.toLowerCase(),
    installedVersion: '1.0.0',
    fixedVersion: null,
    acceptance: null,
    stateOnBranch: 'OPEN',
    new: false,
    finding: {
        id,
        externalId,
        title: `Title of ${externalId}`,
        location: 'pkg:maven/org.x/y',
        scanner: 'trivy',
        kind: 'IMAGE',
        state: 'ACCEPTED',
    },
    observations: [run(1, 'SECURITY.IMAGE')],
    ...extra,
})

const renderTable = (findings) => render(
    <BuildFindingsTable
        branch={{id: 1, name: 'main'}}
        findings={findings}
        totalSize={findings.length}
        loading={false}
        current={1}
        pageSize={20}
        onPageChange={() => {}}
    />
)

describe('Findings of a build', () => {

    it('names the branch in the title of the state column', () => {
        renderTable([row(1, 'CVE-A', 'HIGH')])
        expect(screen.getAllByText('State on main').length).toBeGreaterThan(0)
    })

    it('lists a finding once, with every stamp reporting it, each linking to its run', () => {
        renderTable([row(1, 'CVE-A', 'CRITICAL', {observations: [run(1, 'SECURITY.IMAGE'), run(2, 'SECURITY.DEPS')]})])
        const table = screen.getByTestId('build-findings')
        expect(within(table).getByRole('link', {name: 'CVE-A'})).toHaveAttribute('href', '/extension/findings/finding/1')
        expect(within(table).getByRole('link', {name: 'SECURITY.IMAGE'})).toHaveAttribute('href', '/validationRun/1')
        expect(within(table).getByRole('link', {name: 'SECURITY.DEPS'})).toHaveAttribute('href', '/validationRun/2')
    })

    it('tags the new findings only', () => {
        renderTable([
            row(1, 'CVE-A', 'CRITICAL', {new: true}),
            row(2, 'CVE-B', 'HIGH'),
        ])
        expect(screen.getByTestId('finding-new-1')).toHaveTextContent('new')
        expect(screen.queryByTestId('finding-new-2')).toBeNull()
    })

    it('gives the state on the branch, the one in the project in a tooltip', () => {
        renderTable([row(1, 'CVE-A', 'HIGH')])
        const tag = screen.getByText('Open')
        expect(tag.closest('span[title]')).toHaveAttribute('title', 'In the project: Accepted')
    })

    it('gives the raw severity in a tooltip', () => {
        renderTable([row(1, 'CVE-A', 'HIGH')])
        expect(screen.getByTestId('finding-severity-HIGH').closest('span[title]')).toHaveAttribute('title', 'Reported as high')
    })

    it('lists the components of a finding, sorted, and a dash when none', () => {
        renderTable([
            row(1, 'CVE-A', 'HIGH', {components: ['frontend', 'backend']}),
            row(2, 'CVE-B', 'LOW', {components: []}),
        ])
        const cells = screen.getAllByTestId('finding-components')
        expect(cells[0]).toHaveTextContent('backendfrontend')
        expect(within(cells[0]).getAllByText(/end$/).map(it => it.textContent)).toEqual(['backend', 'frontend'])
        expect(cells[1]).toHaveTextContent('—')
    })
})
