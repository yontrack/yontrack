import React from "react";
import {render, screen, waitFor} from "@testing-library/react";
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

// A block whose component fails on some of its options
jest.mock("../../../../components/framework/widget-block/Text/Block", () => function BrokenTextBlock({options}) {
    if (options.content === "boom") {
        throw new Error("This block is broken")
    }
    return <span>{options.content}</span>
})

describe("ViewRenderer, with a block which fails", () => {

    beforeEach(() => {
        jest.spyOn(console, "error").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
    })

    it("contains the error to the block, the rest of the view being displayed", async () => {
        render(
            <ViewRenderer
                view={{
                    version: 1,
                    blocks: [
                        {type: "Stat", options: {title: "Before", value: 1}},
                        {type: "Text", options: {content: "boom"}},
                        {type: "Text", options: {content: "Fine"}},
                        {type: "Stat", options: {title: "After", value: 2}},
                    ],
                }}
                data={{}}
            />
        )
        expect(await screen.findByTestId("view-block-error")).toHaveTextContent("The block Text cannot be displayed.")
        expect(await screen.findByText("Before")).toBeInTheDocument()
        expect(screen.getByText("Fine")).toBeInTheDocument()
        expect(screen.getByText("After")).toBeInTheDocument()
        expect(screen.getAllByTestId("view-block-error")).toHaveLength(1)
    })

    it("contains the error to one item of a repeat, and to one cell of a table", async () => {
        render(
            <ViewRenderer
                view={{
                    version: 1,
                    blocks: [
                        {type: "Text", repeat: {$path: "/texts"}, options: {content: {$item: ""}}},
                        {
                            type: "Table",
                            options: {
                                rows: {$path: "/texts"},
                                columns: [{title: "Text", cell: {type: "Text", options: {content: {$item: ""}}}}],
                            },
                        },
                    ],
                }}
                data={{texts: ["one", "boom", "three"]}}
            />
        )
        // Once in the repeat, once in the table
        await waitFor(() => expect(screen.getAllByText("three")).toHaveLength(2))
        expect(screen.getAllByText("one")).toHaveLength(2)
        expect(screen.getAllByTestId("view-block-error")).toHaveLength(2)
    })

    it("displays the block again once what it reads no longer fails", async () => {
        const view = {version: 1, blocks: [{type: "Text", options: {content: {$path: "/text"}}}]}
        const {rerender} = render(<ViewRenderer view={view} data={{text: "boom"}}/>)
        expect(await screen.findByTestId("view-block-error")).toBeInTheDocument()
        rerender(<ViewRenderer view={view} data={{text: "Repaired"}}/>)
        expect(await screen.findByText("Repaired")).toBeInTheDocument()
        expect(screen.queryByTestId("view-block-error")).not.toBeInTheDocument()
    })
})
