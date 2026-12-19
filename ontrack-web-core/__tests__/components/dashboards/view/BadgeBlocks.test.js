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

const DATA_URL = 'data:image/png;base64,AAAA'

/**
 * Result of a query, as the configurable widget gets it: the promotions and the validations of a
 * build, selected as the descriptions of the blocks ask.
 */
const data = {
    build: {
        promotionRuns: [
            {id: 501, promotionLevel: {id: 51, name: "GOLD", image: true}},
            {id: 502, promotionLevel: {id: 52, name: "SILVER", image: false}},
        ],
        validationRuns: [
            {
                id: 701,
                lastStatus: {statusID: {id: "PASSED", name: "Passed"}},
                validationStamp: {id: 71, name: "unit-tests", image: false},
            },
            {
                id: 702,
                lastStatus: {statusID: {id: "FAILED", name: "Failed"}},
                validationStamp: {id: 72, name: "ui-tests", image: true},
            },
        ],
    },
    // Queried without what a badge needs
    incomplete: {
        promotionLevel: {name: "BRONZE"},
        validationStamp: {name: "lint"},
        text: "GOLD",
    },
}

const view = (...blocks) => ({version: 1, blocks})

const renderView = async (view, expectedText) => {
    const result = render(<ViewRenderer view={view} data={data}/>)
    // The components of the blocks are loaded by their key
    await screen.findAllByText(expectedText)
    return result
}

const promotionBadge = {
    type: "PromotionBadge",
    options: {promotionLevel: {$item: "/promotionLevel"}, promotionRun: {$item: ""}},
}

const validationBadge = {
    type: "ValidationBadge",
    options: {
        validationStamp: {$item: "/validationStamp"},
        status: {$item: "/lastStatus/statusID"},
        validationRun: {$item: ""},
    },
}

const bodyRows = () => screen.getAllByRole("row").filter(it => within(it).queryAllByRole("cell").length > 0)

describe("Badge blocks", () => {

    beforeEach(() => {
        global.fetch = jest.fn().mockResolvedValue({
            ok: true,
            json: () => Promise.resolve({dataURL: DATA_URL}),
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
    })

    describe("PromotionBadge", () => {

        it("displays the image and the name of a promotion level, without any link", async () => {
            await renderView(view(
                {type: "PromotionBadge", options: {promotionLevel: {$path: "/build/promotionRuns/0/promotionLevel"}}},
                {type: "PromotionBadge", options: {promotionLevel: {$path: "/build/promotionRuns/1/promotionLevel"}}},
            ), "SILVER")
            expect(screen.getByText("GOLD")).toBeInTheDocument()
            // The uploaded image of the level, and the generated icon of a level without one
            expect(await screen.findByTestId("promotion-level-image-51")).toHaveAttribute("src", DATA_URL)
            expect(screen.getByTestId("promotion-level-icon-52")).toBeInTheDocument()
            expect(screen.queryByRole("link")).not.toBeInTheDocument()
        })

        it("links to its promotion run in the cells of a table", async () => {
            await renderView(view({
                type: "Table",
                options: {
                    rows: {$path: "/build/promotionRuns"},
                    columns: [{title: "Promotion", cell: promotionBadge}],
                },
            }), "SILVER")
            const rows = bodyRows()
            expect(rows).toHaveLength(2)
            expect(within(rows[0]).getByRole("link", {name: /GOLD/})).toHaveAttribute("href", "/promotionRun/501")
            expect(await within(rows[0]).findByTestId("promotion-level-image-51")).toBeInTheDocument()
            expect(within(rows[1]).getByRole("link", {name: /SILVER/})).toHaveAttribute("href", "/promotionRun/502")
            expect(within(rows[1]).getByTestId("promotion-level-icon-52")).toBeInTheDocument()
        })

        it("links to its promotion run in the items of a list", async () => {
            await renderView(view({
                type: "List",
                options: {items: {$path: "/build/promotionRuns"}, content: [promotionBadge]},
            }), "SILVER")
            const items = screen.getAllByRole("listitem")
            expect(items).toHaveLength(2)
            expect(within(items[0]).getByRole("link", {name: /GOLD/})).toHaveAttribute("href", "/promotionRun/501")
            expect(within(items[1]).getByRole("link", {name: /SILVER/})).toHaveAttribute("href", "/promotionRun/502")
        })

        it("displays nothing without a promotion level, or without its id", async () => {
            await renderView(view(
                {type: "PromotionBadge", options: {promotionLevel: {$path: "/nope"}}},
                {type: "PromotionBadge", options: {promotionLevel: {$path: "/incomplete/promotionLevel"}}},
                {type: "PromotionBadge", options: {promotionLevel: {$path: "/incomplete/text"}}},
                {type: "PromotionBadge", options: {promotionLevel: {$path: "/build/promotionRuns"}}},
                {type: "Text", options: {content: "After the badges"}},
            ), "After the badges")
            expect(screen.queryByText("BRONZE")).not.toBeInTheDocument()
            expect(screen.queryByText("GOLD")).not.toBeInTheDocument()
            expect(screen.queryByTestId("view-block-error")).not.toBeInTheDocument()
            expect(screen.queryByTestId("view-block-unknown")).not.toBeInTheDocument()
        })

        it("is not a link when its promotion run has no id", async () => {
            await renderView(view({
                type: "PromotionBadge",
                options: {
                    promotionLevel: {$path: "/build/promotionRuns/1/promotionLevel"},
                    promotionRun: {$path: "/incomplete/text"},
                },
            }), "SILVER")
            expect(screen.queryByRole("link")).not.toBeInTheDocument()
        })
    })

    describe("ValidationBadge", () => {

        it("displays the validation stamp and the status, without any link", async () => {
            await renderView(view({
                type: "ValidationBadge",
                options: {
                    validationStamp: {$path: "/build/validationRuns/1/validationStamp"},
                    status: {$path: "/build/validationRuns/1/lastStatus/statusID"},
                },
            }), "ui-tests")
            expect(screen.getByText("Failed")).toBeInTheDocument()
            expect(await screen.findByTestId("validation-stamp-image-72")).toHaveAttribute("src", DATA_URL)
            expect(screen.queryByRole("link")).not.toBeInTheDocument()
        })

        it("links to its validation run in the cells of a table", async () => {
            await renderView(view({
                type: "Table",
                options: {
                    rows: {$path: "/build/validationRuns"},
                    columns: [{title: "Validation", cell: validationBadge}],
                },
            }), "ui-tests")
            const rows = bodyRows()
            expect(rows).toHaveLength(2)
            const passed = within(rows[0]).getByRole("link", {name: /unit-tests/})
            expect(passed).toHaveAttribute("href", "/validationRun/701")
            expect(within(passed).getByText("Passed")).toBeInTheDocument()
            const failed = within(rows[1]).getByRole("link", {name: /ui-tests/})
            expect(failed).toHaveAttribute("href", "/validationRun/702")
            expect(within(failed).getByText("Failed")).toBeInTheDocument()
        })

        it("links to its validation run in the items of a list", async () => {
            await renderView(view({
                type: "List",
                options: {items: {$path: "/build/validationRuns"}, content: [validationBadge]},
            }), "ui-tests")
            const items = screen.getAllByRole("listitem")
            expect(items).toHaveLength(2)
            expect(within(items[0]).getByRole("link", {name: /unit-tests.*Passed/}))
                .toHaveAttribute("href", "/validationRun/701")
            expect(within(items[1]).getByRole("link", {name: /ui-tests.*Failed/}))
                .toHaveAttribute("href", "/validationRun/702")
        })

        it("reads the status of the run when it is given the status holding it", async () => {
            await renderView(view({
                type: "ValidationBadge",
                options: {
                    validationStamp: {$path: "/build/validationRuns/0/validationStamp"},
                    status: {$path: "/build/validationRuns/0/lastStatus"},
                },
            }), "unit-tests")
            expect(screen.getByText("Passed")).toBeInTheDocument()
        })

        it("says that there is no run without a status", async () => {
            await renderView(view(
                {
                    type: "ValidationBadge",
                    options: {validationStamp: {$path: "/build/validationRuns/0/validationStamp"}},
                },
                {
                    type: "ValidationBadge",
                    options: {
                        validationStamp: {$path: "/build/validationRuns/1/validationStamp"},
                        status: {$path: "/build/validationRuns"},
                    },
                },
            ), "ui-tests")
            expect(screen.getAllByText("No run")).toHaveLength(2)
            expect(screen.queryByText("Passed")).not.toBeInTheDocument()
        })

        it("displays nothing without a validation stamp, or without its id", async () => {
            await renderView(view(
                {type: "ValidationBadge", options: {validationStamp: {$path: "/nope"}}},
                {
                    type: "ValidationBadge",
                    options: {
                        validationStamp: {$path: "/incomplete/validationStamp"},
                        status: {$path: "/build/validationRuns/0/lastStatus/statusID"},
                    },
                },
                {type: "ValidationBadge", options: {validationStamp: {$path: "/incomplete/text"}}},
                {type: "Text", options: {content: "After the badges"}},
            ), "After the badges")
            expect(screen.queryByText("lint")).not.toBeInTheDocument()
            expect(screen.queryByText("Passed")).not.toBeInTheDocument()
            expect(screen.queryByText("No run")).not.toBeInTheDocument()
            expect(screen.queryByTestId("view-block-error")).not.toBeInTheDocument()
            expect(screen.queryByTestId("view-block-unknown")).not.toBeInTheDocument()
        })
    })
})
