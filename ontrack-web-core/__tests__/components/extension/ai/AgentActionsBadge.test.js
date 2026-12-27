import "@testing-library/jest-dom"
import {render, screen} from "@testing-library/react"
import AgentActionsBadge from "@components/extension/ai/actions/AgentActionsBadge"

const mockUseQuery = jest.fn()

jest.mock("../../../../components/services/GraphQL", () => ({
    useQuery: (...args) => mockUseQuery(...args),
    callGraphQL: jest.fn(),
}))

const withSummary = (summary) => mockUseQuery.mockReturnValue({data: summary, loading: false, finished: true})

describe('the badge of the agent actions', () => {

    it('counts the pending actions, and links to their page', () => {
        withSummary({available: true, pendingCount: 3})
        render(<AgentActionsBadge href="/extension/ai/agent-actions"/>)
        const badge = screen.getByTestId('agent-actions-badge')
        expect(badge).toHaveAttribute('href', '/extension/ai/agent-actions')
        expect(badge).toHaveAttribute('aria-label', '3 agent actions waiting for your approval')
        expect(screen.getByTestId('agent-actions-badge-count')).toHaveTextContent('3')
    })

    it('is hidden when nothing is pending', () => {
        withSummary({available: true, pendingCount: 0})
        render(<AgentActionsBadge href="/x"/>)
        expect(screen.queryByTestId('agent-actions-badge')).not.toBeInTheDocument()
    })

    it('is hidden when no agent channel is available', () => {
        withSummary({available: false, pendingCount: 2})
        render(<AgentActionsBadge href="/x"/>)
        expect(screen.queryByTestId('agent-actions-badge')).not.toBeInTheDocument()
    })

    it('is hidden before the count arrives', () => {
        withSummary(null)
        render(<AgentActionsBadge href="/x"/>)
        expect(screen.queryByTestId('agent-actions-badge')).not.toBeInTheDocument()
    })
})
