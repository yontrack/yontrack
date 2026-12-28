import "@testing-library/jest-dom"
import {fireEvent, render, screen} from "@testing-library/react"
import BuildSection from "@components/builds/page/BuildSection"

describe("BuildSection", () => {

    it("publishes its id as test id and shows its title, count and content", () => {
        render(<BuildSection id="validations" title="Validations" count={12}>Some runs</BuildSection>)
        const section = screen.getByTestId("validations")
        expect(section).toHaveAttribute("id", "validations")
        expect(section).toHaveTextContent("Validations")
        expect(screen.getByTestId("validations-count")).toHaveTextContent("12")
        expect(screen.getByText("Some runs")).toBeVisible()
    })

    it("collapses and expands its body, and hides its actions while collapsed", () => {
        render(<BuildSection id="findings" title="Findings" extra={<button>Export</button>}>Body</BuildSection>)
        const toggle = screen.getByTestId("findings-toggle")
        expect(toggle).toHaveAttribute("aria-expanded", "true")
        fireEvent.click(toggle)
        expect(toggle).toHaveAttribute("aria-expanded", "false")
        expect(screen.queryByText("Body")).not.toBeInTheDocument()
        expect(screen.queryByRole("button", {name: "Export"})).not.toBeInTheDocument()
        fireEvent.click(toggle)
        expect(screen.getByText("Body")).toBeVisible()
    })

    it("starts collapsed when asked to", () => {
        render(<BuildSection id="activity" title="Activity" defaultCollapsed={true}>Body</BuildSection>)
        expect(screen.queryByText("Body")).not.toBeInTheDocument()
    })

    it("cannot be collapsed when not collapsible, even if asked to start collapsed", () => {
        render(<BuildSection id="promotions" title="Promotions" collapsible={false} defaultCollapsed={true}>Levels</BuildSection>)
        expect(screen.queryByTestId("promotions-toggle")).not.toBeInTheDocument()
        expect(screen.getByRole("heading", {name: "Promotions"})).toBeVisible()
        expect(screen.getByText("Levels")).toBeVisible()
    })

    it("hides the count when there is none", () => {
        render(<BuildSection id="activity" title="Activity">Body</BuildSection>)
        expect(screen.queryByTestId("activity-count")).not.toBeInTheDocument()
    })
})
