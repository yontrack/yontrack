import React, {useState} from "react";
import {fireEvent, render, screen, within} from "@testing-library/react";
import '@testing-library/jest-dom';
import schema from "./viewSchema.json";
import WidgetDesignerBlocks from "@components/dashboards/designer/blocks/WidgetDesignerBlocks";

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

const view = {
    version: 1,
    datasets: {
        runs: {"$path": "/runs"},
    },
    blocks: [
        {type: "Stat", options: {title: "Runs", value: {"$data": "/runs", transforms: [{type: "count"}]}}},
        {
            type: "Table",
            options: {
                rows: {"$data": "/runs"},
                columns: [
                    {title: "Status", cell: {type: "Text", options: {content: {"$item": "/status"}}}},
                ],
            },
        },
    ],
}

const data = {runs: [{status: "PASSED", name: "a"}, {status: "FAILED", name: "b"}]}

const text = (value) => JSON.stringify(value, null, 2)

/**
 * The tab, holding the text of the view as the designer does.
 *
 * @return A function giving the current text
 */
const renderBlocks = (initial = text(view)) => {
    let current = initial
    const Holder = () => {
        const [viewText, setViewText] = useState(initial)
        return (
            <WidgetDesignerBlocks
                viewText={viewText}
                onChange={value => {
                    current = value
                    setViewText(value)
                }}
                schema={schema}
                data={data}
                variables={{}}
                variableNames={["branch"]}
            />
        )
    }
    render(<Holder/>)
    return () => current
}

const currentView = (get) => JSON.parse(get())

const node = (path) => screen.getByTestId(`widget-designer-outline-node-${path}`)

describe("WidgetDesignerBlocks", () => {

    beforeEach(() => {
        jest.spyOn(console, "error").mockImplementation(() => {
        })
        jest.spyOn(console, "warn").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
    })

    it("shows the outline: the datasets, then the blocks, nested as they are", () => {
        renderBlocks()
        const outline = screen.getByTestId("widget-designer-outline")
        const nodes = within(outline).getAllByTestId(/^widget-designer-outline-node-/)
        expect(nodes.map(it => it.getAttribute("data-testid").substring("widget-designer-outline-node-".length))).toEqual([
            "datasets.runs",
            "blocks.0",
            "blocks.1",
            "blocks.1.options.columns.0.cell",
        ])
        expect(node("blocks.0")).toHaveTextContent("Runs")
        expect(node("blocks.0")).toHaveTextContent("Stat")
        expect(node("blocks.1.options.columns.0.cell")).toHaveTextContent("Status")
        expect(node("blocks.1.options.columns.0.cell")).toHaveTextContent("Text")
    })

    it("shows the value a dataset and a binding resolve to in the preview", () => {
        renderBlocks()
        fireEvent.click(node("datasets.runs"))
        expect(screen.getByTestId("widget-designer-dataset-binding-resolved")).toHaveTextContent('[2 items] [{"status":"PASSED"')

        fireEvent.click(node("blocks.0"))
        expect(screen.getByTestId("widget-designer-option-value-binding-resolved")).toHaveTextContent("2")

        // In a cell, $item is the first row
        fireEvent.click(node("blocks.1.options.columns.0.cell"))
        expect(screen.getByTestId("widget-designer-option-content-binding-resolved")).toHaveTextContent('"PASSED"')
    })

    it("says when a binding gives no value", () => {
        renderBlocks(text({
            version: 1,
            blocks: [{type: "Stat", options: {value: {"$path": "/nothing"}}}],
        }))
        fireEvent.click(node("blocks.0"))
        expect(screen.getByTestId("widget-designer-option-value-binding-resolved")).toHaveTextContent("No value")
    })

    it("switches an option between a literal and a binding, rewriting the whole view with its keys in order", () => {
        const get = renderBlocks()
        fireEvent.click(node("blocks.0"))
        const title = screen.getByTestId("widget-designer-option-title")
        expect(within(title).getByTestId("widget-designer-option-title-literal")).toHaveValue("Runs")

        fireEvent.click(within(title).getByText("Binding"))
        const changed = currentView(get)
        expect(changed.blocks[0].options.title).toEqual({"$path": ""})
        expect(Object.keys(changed.blocks[0].options)).toEqual(["title", "value"])
        expect(get()).toBe(text(changed))

        fireEvent.click(within(title).getByText("Literal"))
        expect(currentView(get).blocks[0].options.title).toBe("")
    })

    it("edits a literal", () => {
        const get = renderBlocks()
        fireEvent.click(node("blocks.0"))
        fireEvent.change(screen.getByTestId("widget-designer-option-title-literal"), {target: {value: "All runs"}})
        expect(currentView(get).blocks[0].options.title).toBe("All runs")
        expect(node("blocks.0")).toHaveTextContent("All runs")
        // An optional literal left empty is no option at all
        fireEvent.change(screen.getByTestId("widget-designer-option-title-literal"), {target: {value: ""}})
        expect(Object.keys(currentView(get).blocks[0].options)).toEqual(["value"])
    })

    it("adds a transform to a binding, with its arguments, and removes it", () => {
        const get = renderBlocks()
        fireEvent.click(node("datasets.runs"))
        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-add-transform"))
        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-add-transform-limit"))
        expect(currentView(get).datasets.runs).toEqual({"$path": "/runs", transforms: [{type: "limit", count: 1}]})
        expect(screen.getByTestId("widget-designer-dataset-binding-resolved")).toHaveTextContent("[1 item]")

        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-add-transform"))
        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-add-transform-filter"))
        expect(currentView(get).datasets.runs.transforms[1]).toEqual({type: "filter", by: "", op: "eq"})
        // Its arguments, generated from the schema
        fireEvent.change(screen.getByTestId("widget-designer-dataset-binding-transform-1-by"), {target: {value: "/status"}})
        fireEvent.change(screen.getByTestId("widget-designer-dataset-binding-transform-1-value"), {target: {value: "PASSED"}})
        expect(currentView(get).datasets.runs.transforms[1]).toEqual({type: "filter", by: "/status", op: "eq", value: "PASSED"})

        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-transform-0-remove"))
        expect(currentView(get).datasets.runs.transforms).toEqual([{type: "filter", by: "/status", op: "eq", value: "PASSED"}])
        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-transform-0-remove"))
        expect(currentView(get).datasets.runs).toEqual({"$path": "/runs"})
    })

    it("edits the aggregations of an aggregate", () => {
        const get = renderBlocks()
        fireEvent.click(node("datasets.runs"))
        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-add-transform"))
        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-add-transform-aggregate"))
        expect(currentView(get).datasets.runs.transforms).toEqual([{type: "aggregate", aggregate: {count: {type: "count"}}}])
        fireEvent.change(screen.getByTestId("widget-designer-dataset-binding-transform-0-aggregate-0-name"), {target: {value: "total"}})
        fireEvent.blur(screen.getByTestId("widget-designer-dataset-binding-transform-0-aggregate-0-name"))
        expect(currentView(get).datasets.runs.transforms[0].aggregate).toEqual({total: {type: "count"}})
        expect(screen.getByTestId("widget-designer-dataset-binding-resolved")).toHaveTextContent('{"total":2}')
    })

    it("shows the value of an option read in each row against the first row", () => {
        renderBlocks(text({
            version: 1,
            blocks: [{
                type: "List",
                options: {items: {"$path": "/runs"}, content: [], tone: {"$item": "/status"}},
            }, {
                type: "Table",
                options: {
                    rows: {"$path": "/runs"},
                    columns: [{title: "Name", cell: {type: "Text", options: {content: "x"}}, tone: {"$item": "/name"}}],
                },
            }],
        }))
        fireEvent.click(node("blocks.0"))
        expect(screen.getByTestId("widget-designer-option-tone-binding-resolved")).toHaveTextContent('"PASSED"')
        fireEvent.click(node("blocks.1"))
        expect(screen.getByTestId("widget-designer-option-columns-0-tone-binding-resolved")).toHaveTextContent('"a"')
    })

    it("puts back the name of an aggregation when its new name is refused", () => {
        const get = renderBlocks(text({
            version: 1,
            datasets: {runs: {"$path": "/runs", transforms: [{type: "aggregate", aggregate: {total: {type: "count"}}}]}},
            blocks: [],
        }))
        const name = screen.getByTestId("widget-designer-dataset-binding-transform-0-aggregate-0-name")
        fireEvent.change(name, {target: {value: "key"}})
        fireEvent.blur(name)
        expect(currentView(get).datasets.runs.transforms[0].aggregate).toEqual({total: {type: "count"}})
        expect(name).toHaveValue("total")
    })

    it("keeps a condition value as a text unless another type is chosen", () => {
        const get = renderBlocks()
        fireEvent.click(node("datasets.runs"))
        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-add-transform"))
        fireEvent.click(screen.getByTestId("widget-designer-dataset-binding-add-transform-filter"))
        fireEvent.change(screen.getByTestId("widget-designer-dataset-binding-transform-0-value"), {target: {value: "1"}})
        expect(currentView(get).datasets.runs.transforms[0].value).toBe("1")
        fireEvent.change(screen.getByTestId("widget-designer-dataset-binding-transform-0-value"), {target: {value: "true"}})
        expect(currentView(get).datasets.runs.transforms[0].value).toBe("true")
    })

    it("picks a pointer from the result of the preview", () => {
        const get = renderBlocks(text({
            version: 1,
            blocks: [{type: "Stat", options: {value: {"$path": ""}}}],
        }))
        fireEvent.click(node("blocks.0"))
        fireEvent.click(screen.getByTestId("widget-designer-option-value-binding-pick"))
        const picker = screen.getByTestId("widget-designer-option-value-binding-picker")
        fireEvent.click(within(picker).getByText("runs"))
        expect(currentView(get).blocks[0].options.value).toEqual({"$path": "/runs"})
        expect(screen.getByTestId("widget-designer-option-value-binding-pointer")).toHaveValue("/runs")
    })

    it("changes the source of a binding, at the same place", () => {
        const get = renderBlocks()
        fireEvent.click(node("blocks.0"))
        const option = screen.getByTestId("widget-designer-option-value")
        fireEvent.click(within(option).getByText("$path"))
        expect(currentView(get).blocks[0].options.value).toEqual({"$path": "/runs", transforms: [{type: "count"}]})
        expect(Object.keys(currentView(get).blocks[0].options.value)).toEqual(["$path", "transforms"])
    })

    it("adds, renames and removes datasets", () => {
        const get = renderBlocks()
        fireEvent.click(screen.getByTestId("widget-designer-outline-add-dataset"))
        expect(Object.keys(currentView(get).datasets)).toEqual(["runs", "dataset1"])
        // The new dataset is selected
        const name = screen.getByTestId("widget-designer-dataset-name")
        expect(name).toHaveValue("dataset1")
        fireEvent.change(name, {target: {value: "failed"}})
        fireEvent.blur(name)
        expect(Object.keys(currentView(get).datasets)).toEqual(["runs", "failed"])
        expect(node("datasets.failed")).toBeInTheDocument()

        // A name which is taken is refused
        fireEvent.change(screen.getByTestId("widget-designer-dataset-name"), {target: {value: "runs"}})
        fireEvent.blur(screen.getByTestId("widget-designer-dataset-name"))
        expect(Object.keys(currentView(get).datasets)).toEqual(["runs", "failed"])
        expect(screen.getByTestId("widget-designer-dataset-name-error")).toHaveTextContent("already")
        // Back to its name: no error
        fireEvent.change(screen.getByTestId("widget-designer-dataset-name"), {target: {value: "failed"}})
        fireEvent.blur(screen.getByTestId("widget-designer-dataset-name"))
        expect(screen.queryByTestId("widget-designer-dataset-name-error")).not.toBeInTheDocument()

        fireEvent.click(screen.getByTestId("widget-designer-outline-remove-datasets.failed"))
        expect(Object.keys(currentView(get).datasets)).toEqual(["runs"])
    })

    it("adds, moves and removes blocks", () => {
        const get = renderBlocks()
        fireEvent.click(screen.getByTestId("widget-designer-outline-add-block"))
        fireEvent.click(screen.getByTestId("widget-designer-outline-add-block-Text"))
        expect(currentView(get).blocks.map(it => it.type)).toEqual(["Stat", "Table", "Text"])
        expect(currentView(get).blocks[2]).toEqual({type: "Text", options: {content: ""}})

        fireEvent.click(screen.getByTestId("widget-designer-outline-up-blocks.2"))
        expect(currentView(get).blocks.map(it => it.type)).toEqual(["Stat", "Text", "Table"])
        fireEvent.click(screen.getByTestId("widget-designer-outline-down-blocks.0"))
        expect(currentView(get).blocks.map(it => it.type)).toEqual(["Text", "Stat", "Table"])
        fireEvent.click(screen.getByTestId("widget-designer-outline-remove-blocks.0"))
        expect(currentView(get).blocks.map(it => it.type)).toEqual(["Stat", "Table"])
    })

    it("edits the columns of a table as a list", () => {
        const get = renderBlocks()
        fireEvent.click(node("blocks.1"))
        fireEvent.click(screen.getByTestId("widget-designer-option-columns-add"))
        const columns = currentView(get).blocks[1].options.columns
        expect(columns).toHaveLength(2)
        expect(columns[1]).toEqual({title: "", cell: {type: "Text", options: {content: ""}}})
        fireEvent.change(screen.getByTestId("widget-designer-option-columns-1-title-literal"), {target: {value: "Name"}})
        expect(currentView(get).blocks[1].options.columns[1].title).toBe("Name")
        expect(node("blocks.1.options.columns.1.cell")).toHaveTextContent("Name")
        fireEvent.click(screen.getByTestId("widget-designer-option-columns-0-remove"))
        expect(currentView(get).blocks[1].options.columns.map(it => it.title)).toEqual(["Name"])
    })

    it("is read-only, with a notice, while the view is not JSON", () => {
        const Holder = () => {
            const [viewText, setViewText] = useState(text(view))
            return (
                <>
                    <textarea data-testid="text" value={viewText} onChange={e => setViewText(e.target.value)}/>
                    <WidgetDesignerBlocks
                        viewText={viewText}
                        onChange={setViewText}
                        schema={schema}
                        data={data}
                        variables={{}}
                        variableNames={[]}
                    />
                </>
            )
        }
        render(<Holder/>)
        expect(screen.queryByTestId("widget-designer-blocks-invalid")).not.toBeInTheDocument()
        fireEvent.change(screen.getByTestId("text"), {target: {value: '{"version": 1,'}})
        expect(screen.getByTestId("widget-designer-blocks-invalid")).toHaveTextContent("not valid JSON")
        // The last view which was JSON is still shown, but nothing can be changed
        fireEvent.click(node("blocks.0"))
        expect(screen.getByTestId("widget-designer-option-title-literal")).toBeDisabled()
        expect(screen.getByTestId("widget-designer-outline-add-dataset")).toBeDisabled()
        fireEvent.change(screen.getByTestId("widget-designer-option-title-literal"), {target: {value: "Changed"}})
        expect(screen.getByTestId("text")).toHaveValue('{"version": 1,')
    })
})
