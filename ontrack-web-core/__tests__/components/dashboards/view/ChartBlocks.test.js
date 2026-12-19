import React from "react";
import {render, screen} from "@testing-library/react";
import '@testing-library/jest-dom';

// `ResponsiveContainer` measures its parent, which jsdom lays out at 0×0: the chart is given a
// fixed size instead, so that it draws.
jest.mock("../../../../components/charts/ChartContainer", () => {
    const React = require("react")
    return function ChartContainer({children}) {
        return React.cloneElement(children, {width: 800, height: 400})
    }
})

import ViewRenderer from "@components/dashboards/view/ViewRenderer";

/**
 * Result of a query, as the configurable widget gets it.
 */
const data = {
    labels: {failed: "Failed builds"},
    days: [
        {day: "Mon", builds: 12, stats: {failed: 2}},
        {day: "Tue", builds: 7, stats: {failed: 0}},
        {day: "Wed", builds: 9, stats: {failed: null}},
    ],
    builds: [
        {name: "1", status: "PASSED"},
        {name: "2", status: "FAILED"},
        {name: "3", status: "PASSED"},
        {name: "4", status: "PASSED"},
        {name: "5", status: "WARNING"},
    ],
    statuses: [
        {status: "PASSED", count: 6},
        {status: "FAILED", count: 3},
        {status: "WARNING", count: 1},
        {status: "SKIPPED", count: 0},
        {status: "UNKNOWN", count: "many"},
    ],
    teams: [
        {team: "Delivery", projects: 4},
        {team: "Platform", projects: 3},
        {team: "Mobile", projects: 2},
        {team: "Data", projects: 1},
    ],
    none: [],
}

const view = (...blocks) => ({version: 1, blocks})

const renderView = async (view, testId) => {
    const result = render(<ViewRenderer view={view} data={data}/>)
    // The components of the blocks are loaded by their key
    await screen.findAllByTestId(testId)
    return result
}

const twoSeries = [
    {field: "/builds", label: "Builds"},
    {field: "/stats/failed", label: {$path: "/labels/failed"}},
]

describe("Chart blocks", () => {

    beforeEach(() => {
        jest.spyOn(console, "warn").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
    })

    describe("ChartLine", () => {

        it("draws one line per series, named in the legend, over the categories", async () => {
            const {container} = await renderView(view({
                type: "ChartLine",
                options: {data: {$path: "/days"}, category: "/day", series: twoSeries},
            }), "block-chart-line")

            expect(screen.getByTestId("block-chart-line")).toBeInTheDocument()
            // Each series is a line of its own (#2175)
            expect(container.querySelectorAll(".recharts-line")).toHaveLength(2)
            // The label of a series may be read in the result
            expect(screen.getByText("Failed builds")).toBeInTheDocument()
            // The categories, in the order of the items
            const ticks = [...container.querySelectorAll(".recharts-xAxis .recharts-cartesian-axis-tick-value")]
                .map(it => it.textContent)
            expect(ticks).toEqual(["Mon", "Tue", "Wed"])
            expect(screen.queryByTestId("block-chart-empty")).not.toBeInTheDocument()
        })

        it("has a height of 240 pixels unless told otherwise", async () => {
            await renderView(view(
                {type: "ChartLine", options: {data: {$path: "/days"}, category: "/day", series: twoSeries}},
            ), "block-chart-line")
            expect(screen.getByTestId("block-chart-line")).toHaveStyle({height: "240px"})
        })

        it("takes the height it is given", async () => {
            await renderView(view(
                {type: "ChartLine", options: {data: {$path: "/days"}, category: "/day", series: twoSeries, height: 320}},
            ), "block-chart-line")
            expect(screen.getByTestId("block-chart-line")).toHaveStyle({height: "320px"})
        })

        it("displays the empty state, not an empty chart, when there is no item", async () => {
            const {container} = await renderView(view({
                type: "ChartLine",
                options: {data: {$path: "/none"}, category: "/day", series: twoSeries},
            }), "block-chart-empty")

            expect(screen.getByTestId("block-chart-empty")).toBeInTheDocument()
            expect(container.querySelector(".recharts-wrapper")).not.toBeInTheDocument()
        })

        it("displays the empty state when its data is not an array", async () => {
            const {container} = await renderView(view(
                {type: "ChartLine", options: {data: {$path: "/nowhere"}, category: "/day", series: twoSeries}},
                {type: "ChartLine", options: {data: {$path: "/labels"}, category: "/day", series: twoSeries}},
            ), "block-chart-empty")

            expect(screen.getAllByTestId("block-chart-empty")).toHaveLength(2)
            expect(container.querySelector(".recharts-wrapper")).not.toBeInTheDocument()
        })

        it("displays the empty state when it has no series", async () => {
            const {container} = await renderView(view(
                {type: "ChartLine", options: {data: {$path: "/days"}, category: "/day", series: []}},
                {type: "ChartLine", options: {data: {$path: "/days"}, category: "/day"}},
                // Not a series: no field to read
                {type: "ChartLine", options: {data: {$path: "/days"}, category: "/day", series: [{label: "Builds"}, "builds"]}},
            ), "block-chart-empty")

            expect(screen.getAllByTestId("block-chart-empty")).toHaveLength(3)
            expect(container.querySelector(".recharts-wrapper")).not.toBeInTheDocument()
        })

    })

    describe("ChartBar", () => {

        it("draws one bar per series and per item which has a number", async () => {
            const {container} = await renderView(view({
                type: "ChartBar",
                options: {data: {$path: "/days"}, category: "/day", series: twoSeries},
            }), "block-chart-bar")

            expect(screen.getByTestId("block-chart-bar")).toBeInTheDocument()
            expect(container.querySelectorAll(".recharts-bar")).toHaveLength(2)
            expect(screen.getByText("Failed builds")).toBeInTheDocument()
            const ticks = [...container.querySelectorAll(".recharts-xAxis .recharts-cartesian-axis-tick-value")]
                .map(it => it.textContent)
            expect(ticks).toEqual(["Mon", "Tue", "Wed"])
            // Three days of builds, and one day with failed builds: no bar for zero, nor for no value
            expect(container.querySelectorAll(".recharts-bar-rectangle path")).toHaveLength(4)
        })

        it("draws what the transforms of its data computed", async () => {
            const {container} = await renderView(view({
                type: "ChartBar",
                options: {
                    data: {$path: "/builds", transforms: [{type: "group-by", by: "/status"}]},
                    category: "/key",
                    series: [{field: "/items/0/name", label: "First build"}],
                },
            }), "block-chart-bar")

            const ticks = [...container.querySelectorAll(".recharts-xAxis .recharts-cartesian-axis-tick-value")]
                .map(it => it.textContent)
            expect(ticks).toEqual(["PASSED", "FAILED", "WARNING"])
        })

        it("displays the empty state, not an empty chart, when there is no item", async () => {
            const {container} = await renderView(view({
                type: "ChartBar",
                options: {data: {$path: "/none"}, category: "/day", series: twoSeries},
            }), "block-chart-empty")

            expect(screen.getByTestId("block-chart-empty")).toBeInTheDocument()
            expect(container.querySelector(".recharts-wrapper")).not.toBeInTheDocument()
        })

    })

    describe("ChartPie", () => {

        it("draws one slice per item which has a number above zero, named in the legend", async () => {
            const {container} = await renderView(view({
                type: "ChartPie",
                options: {data: {$path: "/statuses"}, name: "/status", value: "/count"},
            }), "block-chart-pie")

            expect(screen.getByTestId("block-chart-pie")).toBeInTheDocument()
            expect(container.querySelectorAll(".recharts-pie-sector")).toHaveLength(3)
            const legend = [...container.querySelectorAll(".recharts-legend-item-text")].map(it => it.textContent)
            expect(legend).toEqual(["PASSED", "FAILED", "WARNING"])
        })

        it("never gives the same colour to two slices side by side", async () => {
            // Four slices for three colours: the last slice is beside the first one
            const {container} = await renderView(view({
                type: "ChartPie",
                options: {data: {$path: "/teams"}, name: "/team", value: "/projects"},
            }), "block-chart-pie")

            const fills = [...container.querySelectorAll(".recharts-pie-sector path")]
                .map(it => it.getAttribute("fill"))
            expect(fills).toHaveLength(4)
            fills.forEach((fill, index) => {
                expect(fill).toMatch(/^var\(--ot-chart-series-/)
                expect(fill).not.toEqual(fills[(index + 1) % fills.length])
            })
        })

        it("displays the empty state when its values are not numbers", async () => {
            const {container} = await renderView(view({
                type: "ChartPie",
                options: {data: {$path: "/builds"}, name: "/name", value: "/status"},
            }), "block-chart-empty")

            expect(screen.getByTestId("block-chart-empty")).toBeInTheDocument()
            expect(container.querySelector(".recharts-wrapper")).not.toBeInTheDocument()
        })

        it("displays the empty state, not an empty chart, when there is no item", async () => {
            const {container} = await renderView(view({
                type: "ChartPie",
                options: {data: {$path: "/none"}, name: "/status", value: "/count"},
            }), "block-chart-empty")

            expect(screen.getByTestId("block-chart-empty")).toBeInTheDocument()
            expect(container.querySelector(".recharts-wrapper")).not.toBeInTheDocument()
        })

        it("displays the empty state when no item has a value to draw", async () => {
            const {container} = await renderView(view({
                type: "ChartPie",
                options: {
                    data: {$path: "/statuses", transforms: [{type: "sort", by: "/count"}, {type: "limit", count: 1}]},
                    name: "/status",
                    value: "/count",
                },
            }), "block-chart-empty")

            expect(screen.getByTestId("block-chart-empty")).toBeInTheDocument()
            expect(container.querySelector(".recharts-wrapper")).not.toBeInTheDocument()
        })

    })

})
