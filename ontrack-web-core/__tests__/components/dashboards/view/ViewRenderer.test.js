import React from "react";
import {render, screen, within} from "@testing-library/react";
import '@testing-library/jest-dom';
import ViewRenderer from "@components/dashboards/view/ViewRenderer";
import {linkTarget} from "@components/dashboards/view/ViewLink";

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
 * Result of a query, as the configurable widget gets it.
 */
const data = {
    title: "Delivery",
    projects: [
        {
            id: 1,
            name: "yontrack",
            url: "https://yontrack.com",
            branches: [
                {id: 11, name: "main", builds: 30},
                {id: 12, name: "release-6.0", displayName: "release/6.0", builds: 5},
            ],
        },
        {
            id: 2,
            name: "chart",
            url: "javascript:alert(1)",
            branches: [
                {id: 21, name: "main", builds: 7},
            ],
        },
    ],
    build: {id: 100, name: "42", displayName: "6.1.0"},
    promotionLevel: {id: 200, name: "GOLD", image: false},
    validationStamp: {id: 300, name: "unit-tests", image: false},
}

const view = (...blocks) => ({version: 1, blocks})

const renderView = async (view, expectedText) => {
    const result = render(<ViewRenderer view={view} data={data}/>)
    // The components of the blocks are loaded by their key
    if (expectedText) {
        await screen.findAllByText(expectedText)
    }
    return result
}

describe("ViewRenderer", () => {

    beforeEach(() => {
        jest.spyOn(console, "warn").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
    })

    describe("Stat", () => {

        it("displays a value with its title and its unit", async () => {
            await renderView(view({
                type: "Stat",
                options: {
                    title: "Projects",
                    value: {$path: "/projects", transforms: [{type: "count"}]},
                    unit: "projects",
                },
            }), "Projects")
            expect(screen.getByText("2")).toBeInTheDocument()
            expect(screen.getByText("projects")).toBeInTheDocument()
            expect(screen.queryByRole("link")).not.toBeInTheDocument()
        })

        it("links its value to a page of Yontrack or to an external address", async () => {
            await renderView(view(
                {type: "Stat", options: {title: "Internal", value: "one", link: "/project/1"}},
                {type: "Stat", options: {title: "External", value: "two", link: {$path: "/projects/0/url"}}},
            ), "External")
            expect(screen.getByRole("link", {name: "one"})).toHaveAttribute("href", "/project/1")
            const external = screen.getByRole("link", {name: "two"})
            expect(external).toHaveAttribute("href", "https://yontrack.com")
            expect(external).toHaveAttribute("rel", "noopener noreferrer")
        })

        it("never links to anything but a page or an http address", async () => {
            await renderView(view(
                {type: "Stat", options: {title: "Hostile", value: "three", link: {$path: "/projects/1/url"}}},
            ), "Hostile")
            expect(screen.getByText("three")).toBeInTheDocument()
            expect(screen.queryByRole("link")).not.toBeInTheDocument()
            expect(linkTarget("javascript:alert(1)")).toBeNull()
            expect(linkTarget("//evil.example.com")).toBeNull()
            expect(linkTarget("data:text/html,x")).toBeNull()
            expect(linkTarget(12)).toBeNull()
        })

        it("displays nothing for a value whose path is missing, and is not an error", async () => {
            await renderView(view(
                {type: "Stat", options: {title: "Missing", value: {$path: "/nope/deeper"}}},
            ), "Missing")
            expect(screen.queryByTestId("view-block-error")).not.toBeInTheDocument()
            expect(screen.queryByTestId("view-block-unknown")).not.toBeInTheDocument()
        })

        it("is repeated over an array, each item being the current item", async () => {
            await renderView(view({
                type: "Stat",
                repeat: {$path: "/projects"},
                options: {
                    title: {$item: "/name"},
                    value: {$item: "/branches", transforms: [{type: "sum", by: "/builds"}]},
                },
            }), "chart")
            expect(screen.getByText("yontrack")).toBeInTheDocument()
            expect(screen.getByText("35")).toBeInTheDocument()
            expect(screen.getByText("7")).toBeInTheDocument()
        })

        it("is not displayed when there is nothing to repeat over", async () => {
            await renderView(view(
                {type: "Stat", repeat: {$path: "/nope"}, options: {title: "Never", value: 1}},
                {type: "Stat", options: {title: "Always", value: 2}},
            ), "Always")
            expect(screen.queryByText("Never")).not.toBeInTheDocument()
        })
    })

    describe("Text", () => {

        it("displays literals and bindings put end to end", async () => {
            await renderView(view({
                type: "Text",
                options: {content: ["Dashboard: ", {$path: "/title"}, " (", {$path: "/projects", transforms: [{type: "count"}]}, ")"]},
            }), "Dashboard: Delivery (2)")
        })

        it("displays one literal or one binding", async () => {
            await renderView(view(
                {type: "Text", options: {content: {$path: "/title"}}},
                {type: "Text", options: {content: "Some text"}},
            ), "Some text")
            expect(screen.getByText("Delivery")).toBeInTheDocument()
        })

        it("never reads HTML nor an interpolation", async () => {
            const {container} = await renderView(view(
                {type: "Text", options: {content: "<b>bold</b> {{title}} ${title}"}},
            ), "<b>bold</b> {{title}} ${title}")
            expect(container.querySelector("b")).toBeNull()
        })
    })

    describe("List", () => {

        it("displays its blocks once per item, the item being their current item", async () => {
            await renderView(view({
                type: "List",
                options: {
                    items: {$path: "/projects"},
                    content: [
                        {type: "Text", options: {content: ["Project ", {$item: "/name"}]}},
                        {type: "Text", options: {content: [{$item: "/branches", transforms: [{type: "count"}]}, " branch(es)"]}},
                    ],
                },
            }), "Project chart")
            const items = screen.getAllByRole("listitem")
            expect(items).toHaveLength(2)
            expect(within(items[0]).getByText("Project yontrack")).toBeInTheDocument()
            expect(within(items[0]).getByText("2 branch(es)")).toBeInTheDocument()
            expect(within(items[1]).getByText("1 branch(es)")).toBeInTheDocument()
        })

        it("nests a repeat over an array of the current item", async () => {
            await renderView(view({
                type: "List",
                options: {
                    items: {$path: "/projects"},
                    content: [
                        {
                            type: "Text",
                            repeat: {$item: "/branches"},
                            // /id is the one of the branch: the project is out of reach
                            options: {content: [{$item: "/id"}, ":", {$item: "/name"}, "@", {$path: "/title"}]},
                        },
                    ],
                },
            }), "21:main@Delivery")
            expect(screen.getByText("11:main@Delivery")).toBeInTheDocument()
            expect(screen.getByText("12:release-6.0@Delivery")).toBeInTheDocument()
        })

        it("is empty without any item", async () => {
            await renderView(view(
                {type: "List", options: {items: {$path: "/nope"}, content: [{type: "Text", options: {content: "x"}}]}},
                {type: "Text", options: {content: "After the list"}},
            ), "After the list")
            expect(screen.queryByRole("listitem")).not.toBeInTheDocument()
        })
    })

    describe("Table", () => {

        it("displays one row per item, the cells of a row reading that item", async () => {
            await renderView(view({
                type: "Table",
                options: {
                    rows: {$path: "/projects/0/branches", transforms: [{type: "sort", by: "/builds"}]},
                    columns: [
                        {title: "Branch", cell: {type: "Text", options: {content: {$item: "/name"}}}},
                        {
                            title: {$path: "/title"},
                            cell: {type: "Stat", options: {value: {$item: "/builds"}, unit: "builds"}},
                        },
                    ],
                },
            }), "release-6.0")
            expect(screen.getByRole("columnheader", {name: "Branch"})).toBeInTheDocument()
            expect(screen.getByRole("columnheader", {name: "Delivery"})).toBeInTheDocument()
            const rows = screen.getAllByRole("row").filter(it => within(it).queryAllByRole("cell").length > 0)
            expect(rows).toHaveLength(2)
            // Sorted by the number of builds
            expect(within(rows[0]).getByText("release-6.0")).toBeInTheDocument()
            expect(within(rows[0]).getByText("5")).toBeInTheDocument()
            expect(within(rows[1]).getByText("main")).toBeInTheDocument()
            expect(within(rows[1]).getByText("30")).toBeInTheDocument()
        })
    })

    describe("EntityLink", () => {

        it("links to a project, a branch, a build, a promotion level and a validation stamp", async () => {
            await renderView(view(
                {type: "EntityLink", options: {kind: "PROJECT", entity: {$path: "/projects/0"}}},
                {type: "EntityLink", options: {kind: "BRANCH", entity: {$path: "/projects/0/branches/1"}}},
                {type: "EntityLink", options: {kind: "BUILD", entity: {$path: "/build"}}},
                {type: "EntityLink", options: {kind: "PROMOTION_LEVEL", entity: {$path: "/promotionLevel"}}},
                {type: "EntityLink", options: {kind: "VALIDATION_STAMP", entity: {$path: "/validationStamp"}}},
            ), "unit-tests")
            expect(screen.getByRole("link", {name: "yontrack"})).toHaveAttribute("href", "/project/1")
            expect(screen.getByRole("link", {name: "release/6.0"})).toHaveAttribute("href", "/branch/12")
            expect(screen.getByRole("link", {name: "6.1.0"})).toHaveAttribute("href", "/build/100")
            expect(screen.getByRole("link", {name: /GOLD/})).toHaveAttribute("href", "/promotionLevel/200")
            expect(screen.getByRole("link", {name: /unit-tests/})).toHaveAttribute("href", "/validationStamp/300")
        })

        it("takes its text from an option, and its entity from the current item", async () => {
            await renderView(view({
                type: "EntityLink",
                repeat: {$path: "/projects"},
                options: {kind: "PROJECT", entity: {$item: ""}, text: "Open"},
            }), "Open")
            expect(screen.getAllByRole("link", {name: "Open"})).toHaveLength(2)
            expect(screen.getAllByRole("link").map(it => it.getAttribute("href")))
                .toEqual(["/project/1", "/project/2"])
        })

        it("displays nothing without an entity, or without its id", async () => {
            await renderView(view(
                {type: "EntityLink", options: {kind: "PROJECT", entity: {$path: "/nope"}}},
                {type: "EntityLink", options: {kind: "PROJECT", entity: {$path: "/title"}}},
                {type: "EntityLink", options: {kind: "BUILD", entity: {$path: "/projects/0/branches"}}},
                {type: "EntityLink", options: {kind: "CONSTRUCTOR", entity: {$path: "/build"}}},
                {type: "Text", options: {content: "After the links"}},
            ), "After the links")
            expect(screen.queryByRole("link")).not.toBeInTheDocument()
            expect(screen.queryByTestId("view-block-error")).not.toBeInTheDocument()
        })
    })

    describe("Unknown blocks", () => {

        it("displays a placeholder naming the type, and the other blocks", async () => {
            await renderView(view(
                {type: "Text", options: {content: "Before"}},
                {type: "extension/gone/Gauge", options: {level: 3}},
                {type: "Text", options: {content: "After"}},
            ), "After")
            expect(await screen.findByTestId("view-block-unknown"))
                .toHaveTextContent("Unknown block: extension/gone/Gauge")
            expect(screen.getByText("Before")).toBeInTheDocument()
        })

        it("never loads anything which is not the key of a block", async () => {
            await renderView(view(
                {type: "../../common/InlineError", options: {message: "Loaded"}},
                {type: "Stat/../Text", options: {content: "Loaded"}},
                {type: 12},
                {options: {content: "Loaded"}},
                "Text",
                {type: "Text", options: {content: "After"}},
            ), "After")
            expect(screen.getAllByTestId("view-block-unknown")).toHaveLength(5)
            expect(screen.getByText("Unknown block: ../../common/InlineError")).toBeInTheDocument()
            expect(screen.getAllByText("Unknown block: no type")).toHaveLength(2)
            expect(screen.queryByText("Loaded")).not.toBeInTheDocument()
        })

        it("displays the placeholder in place of an unknown block held by another block", async () => {
            await renderView(view({
                type: "Table",
                options: {
                    rows: {$path: "/projects"},
                    columns: [
                        {title: "Name", cell: {type: "Text", options: {content: {$item: "/name"}}}},
                        {title: "Gauge", cell: {type: "Gauge"}},
                    ],
                },
            }), "chart")
            expect(await screen.findAllByText("Unknown block: Gauge")).toHaveLength(2)
        })
    })

    describe("View", () => {

        it("displays the blocks in their order", async () => {
            await renderView(view(
                {type: "Text", options: {content: "First"}},
                {type: "Stat", options: {title: "Second", value: 2}},
                {type: "Text", options: {content: "Third"}},
            ), "Third")
            expect(screen.getByTestId("view")).toHaveTextContent(/First.*Second.*Third/)
        })

        it("displays nothing without a view, and an empty view", async () => {
            const {container, rerender} = render(<ViewRenderer view={null} data={data}/>)
            expect(container).toBeEmptyDOMElement()
            rerender(<ViewRenderer view={view()} data={data}/>)
            expect(screen.getByTestId("view")).toHaveTextContent("")
            rerender(<ViewRenderer view={{version: 1}} data={data}/>)
            expect(screen.getByTestId("view")).toHaveTextContent("")
        })

        it("displays a view without any result", async () => {
            render(<ViewRenderer view={view({type: "Stat", options: {title: "No data", value: {$path: "/title"}}})}
                                 data={undefined}/>)
            expect(await screen.findByText("No data")).toBeInTheDocument()
        })

        it("says so when the version of the view is not one it can display", () => {
            render(<ViewRenderer view={{version: 2, blocks: [{type: "Text", options: {content: "Hidden"}}]}}
                                 data={data}/>)
            expect(screen.getByTestId("view-version-unknown")).toHaveTextContent("version 2")
            expect(screen.queryByText("Hidden")).not.toBeInTheDocument()
        })

        it("displays the new result when the data changes", async () => {
            const titleView = view({type: "Text", options: {content: {$path: "/title"}}})
            const {rerender} = render(<ViewRenderer view={titleView} data={{title: "Before"}}/>)
            expect(await screen.findByText("Before")).toBeInTheDocument()
            rerender(<ViewRenderer view={titleView} data={{title: "After"}}/>)
            expect(await screen.findByText("After")).toBeInTheDocument()
        })
    })
})
