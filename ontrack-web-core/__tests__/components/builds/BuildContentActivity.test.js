import "@testing-library/jest-dom"
import {render, screen, within} from "@testing-library/react"
import BuildContentActivity from "@components/builds/BuildContentActivity"

jest.mock("../../../components/builds/BuildContentNotifications", () => ({
    __esModule: true,
    default: () => <div data-testid="notifications">Notifications</div>,
}))

jest.mock("../../../components/builds/BuildContentAgents", () => ({
    __esModule: true,
    default: () => <div data-testid="agents">Agents</div>,
}))

const mockHasAgentsSection = jest.fn()

jest.mock("../../../components/builds/agents/buildAgents", () => ({
    hasAgentsSection: (...args) => mockHasAgentsSection(...args),
}))

describe('Activity section of the build page', () => {

    it('holds the notifications and, when there is something to show, the agents', () => {
        mockHasAgentsSection.mockReturnValue(true)
        render(<BuildContentActivity build={{id: 42}}/>)
        const section = screen.getByTestId('activity')
        expect(section.tagName).toBe('SECTION')
        expect(within(section).getByText('Activity', {exact: true})).toBeInTheDocument()
        expect(within(section).getByTestId('notifications')).toBeInTheDocument()
        expect(within(section).getByTestId('agents')).toBeInTheDocument()
    })

    it('leaves the agents out when there is nothing to show', () => {
        mockHasAgentsSection.mockReturnValue(false)
        render(<BuildContentActivity build={{id: 42}}/>)
        expect(within(screen.getByTestId('activity')).getByTestId('notifications')).toBeInTheDocument()
        expect(screen.queryByTestId('agents')).not.toBeInTheDocument()
    })
})
