import React from "react";
import {render, screen, within} from "@testing-library/react";
import '@testing-library/jest-dom';
import ViewRenderer from "@components/dashboards/view/ViewRenderer";

// antd's Table asks for the breakpoints of the screen, which jsdom does not have
Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: (query) => ({
        matches: false,
        media: query,
        onchange: null,
        addListener: () => {
        },
        removeListener: () => {
        },
        addEventListener: () => {
        },
        removeEventListener: () => {
        },
        dispatchEvent: () => false,
    }),
})

/**
 * Datasets, variables and tones in a view (#2286).
 */

const data = {
    runs: [
        {stamp: "ui", status: "PASSED"},
        {stamp: "api", status: "FAILED"},
        {stamp: "docs", status: "PASSED"},
        {stamp: "dast", status: "WARNING"},
    ],
}

const datasets = {
    runs: {$path: "/runs"},
    summary: {
        $data: "/runs", transforms: [
            {
                type: "aggregate", aggregate: {
                    total: {type: "count"},
                    passed: {type: "count", where: {by: "/status", op: "eq", value: "PASSED"}},
                }
            },
            {type: "derive", name: "rate", op: "percent", of: ["/passed", "/total"]},
        ]
    },
}

const threshold = {
    type: "threshold",
    steps: [{from: 90, tone: "success"}, {from: 40, tone: "warning"}],
    default: "error",
}

const statusTone = {type: "lookup", values: {FAILED: "error", WARNING: "warning"}, default: "neutral"}

const renderView = async (view, expectedText, variables = {}) => {
    const result = render(<ViewRenderer view={{version: 1, ...view}} data={data} variables={variables}/>)
    await screen.findAllByText(expectedText)
    return result
}

describe("ViewRenderer - datasets, variables and tones", () => {

    beforeEach(() => {
        jest.spyOn(console, "warn").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
    })

    it("reads the datasets of the view", async () => {
        await renderView({
            datasets,
            blocks: [{
                type: "Stat", options: {
                    title: "Pass rate",
                    value: {$data: "/summary/rate", format: {type: "number", decimals: 1, unit: "%"}},
                }
            }],
        }, "Pass rate")
        expect(screen.getByText("50.0%")).toBeInTheDocument()
    })

    it("reads the variables of the definition", async () => {
        await renderView({
            blocks: [
                {type: "Text", options: {content: ["Branch ", {$var: "branch"}]}},
                {
                    type: "Stat", options: {
                        title: "Runs of the stamp",
                        value: {
                            $path: "/runs",
                            transforms: [{type: "filter", by: "/stamp", op: "eq", value: {$var: "stamp"}}, {type: "count"}]
                        },
                    }
                },
            ],
        }, "Branch main", {branch: "main", stamp: "ui"})
        expect(screen.getByText("1")).toBeInTheDocument()
    })

    it("shows a value in a tone, with its icon", async () => {
        await renderView({
            datasets,
            blocks: [{
                type: "Stat", options: {
                    title: "Pass rate",
                    value: {$data: "/summary/rate", format: {type: "number", unit: "%"}},
                    tone: {$data: "/summary/rate", format: threshold},
                }
            }],
        }, "Pass rate")
        expect(screen.getByText("50%").closest("[data-tone]")).toHaveAttribute("data-tone", "warning")
        expect(screen.getByRole("img", {name: "Warning"})).toBeInTheDocument()
    })

    it("shows a text in a literal tone", async () => {
        await renderView({
            blocks: [{type: "Text", options: {content: "All good", tone: "success"}}],
        }, "All good")
        expect(screen.getByText("All good").closest("[data-tone]")).toHaveAttribute("data-tone", "success")
        expect(screen.getByRole("img", {name: "Success"})).toBeInTheDocument()
    })

    it("shows no icon for the neutral tone, nor for an unknown one", async () => {
        await renderView({
            blocks: [
                {type: "Text", options: {content: "Plain", tone: "neutral"}},
                {type: "Text", options: {content: "Odd", tone: "#ff0000"}},
            ],
        }, "Odd")
        expect(screen.queryByRole("img")).not.toBeInTheDocument()
        expect(screen.getByText("Odd").closest("[data-tone]")).toBeNull()
    })

    it("gives a tone to the cells of a column, read in each row", async () => {
        await renderView({
            blocks: [{
                type: "Table", options: {
                    rows: {$path: "/runs", transforms: [{type: "filter", by: "/status", op: "ne", value: "PASSED"}]},
                    columns: [
                        {title: "Stamp", cell: {type: "Text", options: {content: {$item: "/stamp"}}}},
                        {
                            title: "Status",
                            cell: {type: "Text", options: {content: {$item: "/status"}}},
                            tone: {$item: "/status", format: statusTone},
                        },
                    ],
                }
            }],
        }, "api")
        const rows = screen.getAllByRole("row").filter(it => within(it).queryAllByRole("cell").length > 0)
        expect(rows).toHaveLength(2)
        expect(within(rows[0]).getByText("FAILED").closest("[data-tone]")).toHaveAttribute("data-tone", "error")
        expect(within(rows[1]).getByText("WARNING").closest("[data-tone]")).toHaveAttribute("data-tone", "warning")
        // The other column has no tone
        expect(within(rows[0]).getByText("api").closest("[data-tone]")).toBeNull()
    })

    it("gives a tone to each line of a list, read in the line", async () => {
        await renderView({
            blocks: [{
                type: "List", options: {
                    items: {$path: "/runs"},
                    content: [{type: "Text", options: {content: {$item: "/stamp"}}}],
                    tone: {$item: "/status", format: statusTone},
                }
            }],
        }, "api")
        expect(screen.getByText("api").closest("[data-tone]")).toHaveAttribute("data-tone", "error")
        expect(screen.getByText("dast").closest("[data-tone]")).toHaveAttribute("data-tone", "warning")
        expect(screen.getByText("ui").closest("[data-tone]")).toHaveAttribute("data-tone", "neutral")
    })
})
