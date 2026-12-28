import "@testing-library/jest-dom"
import {fireEvent, render, screen, within} from "@testing-library/react"
import BuildContentBuildLinks from "@components/builds/BuildContentBuildLinks"

const mockUseQuery = jest.fn()

jest.mock("../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
}))

const link = (id, project, qualifier = '', promotionRuns = []) => ({
    qualifier,
    build: {
        id,
        name: `${id}`,
        releaseProperty: null,
        branch: {id: id * 10, name: 'main', project: {id: id * 100, name: project}},
        promotionRuns,
    },
})

const silver = {
    id: 501,
    creation: {time: '2026-12-26T10:00:00'},
    promotionLevel: {id: 5, name: 'SILVER', description: '', image: false},
}

const links = {
    usingQualified: {
        pageInfo: {totalSize: 12, nextPage: {offset: 10, size: 10}},
        pageItems: [link(1, 'ledger-core', '', [silver]), link(2, 'auth-sdk', 'java')],
    },
    usedByQualified: {
        pageInfo: {totalSize: 0, nextPage: null},
        pageItems: [],
    },
}

// As `useQuery`, the same data object from one render to the next, for the same page
const results = {
    usingQualified: {data: {build: {usingQualified: links.usingQualified}}, loading: false, finished: true},
    usedByQualified: {data: {build: {usedByQualified: links.usedByQualified}}, loading: false, finished: true},
    nextPage: {
        data: {
            build: {
                usingQualified: {
                    pageInfo: {totalSize: 12, nextPage: null},
                    pageItems: [link(3, 'fx-rates')],
                },
            },
        },
        loading: false,
        finished: true,
    },
}

beforeEach(() => {
    mockUseQuery.mockReset()
    mockUseQuery.mockImplementation((query, {variables}) => {
        if (query.includes('usingQualified')) {
            return variables.offset > 0 ? results.nextPage : results.usingQualified
        } else {
            return results.usedByQualified
        }
    })
})

describe('Build links section of the build page', () => {

    it('is one section holding the Dependencies and the Consumers, with both counts in its head', () => {
        render(<BuildContentBuildLinks build={{id: 42}}/>)
        const section = screen.getByTestId('build-links')
        expect(section.tagName).toBe('SECTION')
        expect(within(section).getByText('Build links', {exact: true})).toBeInTheDocument()
        expect(screen.getByTestId('build-links-count')).toHaveTextContent('12 · 0')

        const using = within(section).getByTestId('links-using')
        expect(within(using).getByRole('heading', {level: 3, name: /Dependencies/})).toBeInTheDocument()
        expect(screen.getByTestId('links-using-count')).toHaveTextContent('12')

        const usedBy = within(section).getByTestId('links-usedby')
        expect(within(usedBy).getByRole('heading', {level: 3, name: /Consumers/})).toBeInTheDocument()
        expect(screen.getByTestId('links-usedby-count')).toHaveTextContent('0')
    })

    it('links to the graph of the build links', () => {
        render(<BuildContentBuildLinks build={{id: 42}}/>)
        expect(screen.getByTestId('build-links-graph')).toHaveAttribute('href', '/build/42/links')
    })

    it('lists each link with its project, qualifier, build and promotions', () => {
        render(<BuildContentBuildLinks build={{id: 42}}/>)
        const using = screen.getByTestId('links-using')
        expect(within(using).getAllByRole('listitem')).toHaveLength(2)

        const first = screen.getByTestId('links-using-item-1')
        expect(within(first).getByRole('link', {name: 'ledger-core'})).toHaveAttribute('href', '/project/100')
        expect(within(first).getByRole('link', {name: '1'})).toHaveAttribute('href', '/build/1')
        expect(within(first).getByTestId('promotion-run-link-501')).toBeInTheDocument()

        const second = screen.getByTestId('links-using-item-2')
        expect(within(second).getByText('java')).toBeInTheDocument()
        expect(within(second).getByText('no promotion')).toBeInTheDocument()
    })

    it('offers to load more links only when there are more, and gives a filter per block', () => {
        render(<BuildContentBuildLinks build={{id: 42}}/>)
        expect(screen.getByTestId('links-using-more')).toBeEnabled()
        expect(screen.queryByTestId('links-usedby-more')).not.toBeInTheDocument()
        expect(within(screen.getByTestId('links-using')).getByPlaceholderText('Project filter')).toBeInTheDocument()
        expect(within(screen.getByTestId('links-usedby')).getByPlaceholderText('Project filter')).toBeInTheDocument()
    })

    it('says when there is no consumer', () => {
        render(<BuildContentBuildLinks build={{id: 42}}/>)
        expect(screen.getByTestId('links-usedby-empty')).toHaveTextContent('No consumer yet.')
    })

    it('loads the next page of links when asked to', () => {
        render(<BuildContentBuildLinks build={{id: 42}}/>)
        fireEvent.click(screen.getByTestId('links-using-more'))
        const lastUsing = mockUseQuery.mock.calls.filter(([query]) => query.includes('usingQualified')).pop()
        expect(lastUsing[1].variables).toMatchObject({offset: 10, size: 10})
        // The next page is appended to the links already loaded
        expect(within(screen.getByTestId('links-using')).getAllByRole('listitem')).toHaveLength(3)
        expect(screen.getByTestId('links-using-item-3')).toBeInTheDocument()
        expect(screen.queryByTestId('links-using-more')).not.toBeInTheDocument()
    })
})
