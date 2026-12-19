import React from "react";
import {render, screen, within} from "@testing-library/react";
import '@testing-library/jest-dom';
import ShareDashboardConfirmation, {
    privateWidgetDefinitions,
    shareDashboardOkText
} from "@components/dashboards/ShareDashboardConfirmation";

const dashboard = (definitions) => ({
    uuid: "d-1",
    name: "My dashboard",
    userScope: "PRIVATE",
    privateWidgetDefinitions: definitions,
})

describe("Sharing a dashboard which uses only shared widget definitions", () => {

    it("tells that the dashboard becomes visible to all, for good", () => {
        render(<ShareDashboardConfirmation dashboard={dashboard([])}/>)
        const confirmation = screen.getByTestId("share-dashboard-confirmation")
        expect(confirmation).toHaveTextContent('The "My dashboard" dashboard will be visible to all users.')
        expect(confirmation).toHaveTextContent("Sharing cannot be undone: a shared dashboard cannot be made private again.")
    })

    it("does not mention any widget definition", () => {
        render(<ShareDashboardConfirmation dashboard={dashboard([])}/>)
        expect(screen.queryByTestId("share-dashboard-definitions")).not.toBeInTheDocument()
        expect(shareDashboardOkText(dashboard([]))).toBe("Share the dashboard")
    })

    it("copes with a dashboard which does not say which definitions it uses", () => {
        const builtIn = {uuid: "0", name: "Default dashboard"}
        expect(privateWidgetDefinitions(builtIn)).toEqual([])
        expect(privateWidgetDefinitions(undefined)).toEqual([])
        expect(shareDashboardOkText(builtIn)).toBe("Share the dashboard")
    })

})

describe("Sharing a dashboard which uses private widget definitions", () => {

    const definitions = [
        {id: "wd-1", name: "Builds per day"},
        {id: "wd-2", name: "Projects like"},
    ]

    it("offers to share the definitions too, by name", () => {
        render(<ShareDashboardConfirmation dashboard={dashboard(definitions)}/>)
        const offer = screen.getByTestId("share-dashboard-definitions")
        expect(offer).toHaveTextContent("It uses widget definitions which are private.")
        expect(offer).toHaveTextContent("they will be shared too")
        expect(within(offer).getAllByRole("listitem").map(it => it.textContent)).toEqual([
            "Builds per day",
            "Projects like",
        ])
        expect(screen.getByTestId("share-dashboard-definition-wd-2")).toHaveTextContent("Projects like")
    })

    it("tells that the definitions cannot be made private again either", () => {
        render(<ShareDashboardConfirmation dashboard={dashboard(definitions)}/>)
        expect(screen.getByTestId("share-dashboard-confirmation")).toHaveTextContent(
            "Sharing cannot be undone: a shared dashboard or a shared widget definition cannot be made private again."
        )
    })

    it("names what the confirmation shares", () => {
        expect(shareDashboardOkText(dashboard(definitions)))
            .toBe("Share the dashboard and its 2 widget definitions")
        expect(shareDashboardOkText(dashboard(definitions.slice(0, 1))))
            .toBe("Share the dashboard and its widget definition")
    })

    it("speaks of one definition when there is only one", () => {
        render(<ShareDashboardConfirmation dashboard={dashboard(definitions.slice(0, 1))}/>)
        const offer = screen.getByTestId("share-dashboard-definitions")
        expect(offer).toHaveTextContent("It uses a widget definition which is private.")
        expect(offer).toHaveTextContent("it will be shared too")
    })

})
