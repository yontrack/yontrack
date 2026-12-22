import React from "react";
import {fireEvent, render, screen, waitFor, within} from "@testing-library/react";
import '@testing-library/jest-dom';
import WidgetDesigner from "@components/dashboards/designer/WidgetDesigner";
import {UserContext} from "@components/providers/UserProvider";
import viewSchema from "./viewSchema.json";

jest.mock("next-auth/react", () => ({
    signOut: jest.fn(),
}))

// Ace does not run in jsdom: an editor is a plain text area here
jest.mock("react-ace", () => {
    const React = require("react")
    return {
        __esModule: true,
        default: ({name, value, onChange, readOnly}) =>
            React.createElement("textarea", {
                "data-testid": `ace-${name ?? "display"}`,
                value: value ?? "",
                readOnly,
                onChange: e => onChange?.(e.target.value),
            }),
    }
})

// The conversation has its own tests: here, what the designer gives it and does with a proposal
jest.mock("../../../../components/dashboards/designer/assistant/WidgetDesignerAssistant", () => ({
    __esModule: true,
    default: ({draftId, onAccept, beforeSend}) => {
        const React = require("react")
        return React.createElement(
            "button",
            {
                "data-testid": "assistant",
                onClick: async () => {
                    await beforeSend()
                    onAccept({
                        query: "query Accepted { projects { id } }",
                        variables: [],
                        view: {version: 1, blocks: [{type: "Stat", options: {title: "Accepted", value: {"$path": "/projects"}}}]},
                    })
                },
            },
            draftId
        )
    },
}))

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

const view = (title) => ({
    version: 1,
    blocks: [
        {type: "Stat", options: {title, value: {"$path": "/projects", transforms: [{type: "count"}]}}},
    ],
})

const draft = (fields = {}) => ({
    id: "d-1",
    name: "Projects",
    description: "Number of projects",
    scope: "PRIVATE",
    state: "DRAFT",
    draftOf: null,
    query: "query Projects { projects { id } }",
    variables: [],
    view: view("How many projects"),
    authorizations: {edit: true, share: false},
    ...fields,
})

const OPERATIONS = [
    "widgetViewSchema",
    "saveWidgetDefinitionDraft",
    "widgetDefinitionValidation",
    "publishWidgetDefinition",
    "shareWidgetDefinition",
]

/**
 * The GraphQL proxy, as the browser calls it. The operations of the designer are answered by
 * `answers`, by name; anything else is the query of the definition, running for the preview.
 *
 * @return The requests which were sent: `{operation, variables}`, `operation` being `preview` for
 * the query of the definition
 */
const mockGraphQL = (answers = {}) => {
    const sent = []
    const all = {
        saveWidgetDefinitionDraft: () => ({widgetDefinition: {id: "d-1"}, errors: null}),
        widgetDefinitionValidation: () => ({problems: []}),
        publishWidgetDefinition: () => ({
            widgetDefinition: {id: "d-1", name: "Projects", scope: "PRIVATE", state: "PUBLISHED"},
            errors: null,
            problems: null,
        }),
        shareWidgetDefinition: () => ({errors: null}),
        widgetViewSchema: () => viewSchema,
        preview: () => ({projects: [{id: 1}, {id: 2}, {id: 3}]}),
        ...answers,
    }
    global.fetch = jest.fn(async (url, {body}) => {
        const request = JSON.parse(body)
        // The schema of the views is a field without arguments
        const operation = OPERATIONS.find(name => request.query.includes(`${name}(`) || request.query.includes(`${name}\n`)) ?? "preview"
        sent.push({operation, variables: request.variables, query: request.query})
        const answer = all[operation](request.variables)
        if (answer.error) {
            return {
                ok: false,
                status: 500,
                json: async () => ({error: {response: {errors: [{message: answer.error}]}}}),
            }
        }
        return {
            ok: true,
            status: 200,
            json: async () => operation === "preview" ? answer : {[operation]: answer},
        }
    })
    return sent
}

const renderDesigner = (props = {}, user = {authorizations: {}}) => {
    const onPublished = jest.fn()
    render(
        <UserContext.Provider value={user}>
            <WidgetDesigner
                draft={draft()}
                published={null}
                canShare={false}
                onPublished={onPublished}
                saveDelay={10}
                {...props}
            />
        </UserContext.Provider>
    )
    return onPublished
}

const lastOf = (sent, operation) => {
    const all = sent.filter(it => it.operation === operation)
    return all[all.length - 1]
}

describe("WidgetDesigner", () => {

    beforeEach(() => {
        jest.spyOn(console, "error").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
    })

    it("shows the draft: its name, its description, its query, its view, and its preview", async () => {
        mockGraphQL()
        renderDesigner()

        expect(screen.getByTestId("widget-designer-name")).toHaveValue("Projects")
        expect(screen.getByTestId("widget-designer-description")).toHaveValue("Number of projects")
        expect(screen.getByTestId("ace-widget-designer-query")).toHaveValue("query Projects { projects { id } }")

        // The query ran as the user, and the view displays its result
        const preview = screen.getByTestId("widget-designer-preview-widget")
        expect(await within(preview).findByText("How many projects")).toBeInTheDocument()
        expect(within(preview).getByText("3")).toBeInTheDocument()
    })

    it("saves every change to the draft, without being asked", async () => {
        const sent = mockGraphQL()
        renderDesigner()

        fireEvent.change(screen.getByTestId("widget-designer-name"), {target: {value: "All projects"}})

        await waitFor(() => expect(lastOf(sent, "saveWidgetDefinitionDraft")).toBeDefined())
        expect(lastOf(sent, "saveWidgetDefinitionDraft").variables).toEqual({
            id: "d-1",
            name: "All projects",
            description: "Number of projects",
            query: "query Projects { projects { id } }",
            variables: [],
            view: view("How many projects"),
        })
        await waitFor(() => expect(screen.getByTestId("widget-designer-save-status")).toHaveTextContent("Draft saved"))
        // There is no way to save but this one
        expect(screen.queryByRole("button", {name: /save/i})).not.toBeInTheDocument()
    })

    it("shows the problems of the validation against the tab they belong to, and refuses to publish", async () => {
        mockGraphQL({
            widgetDefinitionValidation: ({query}) => ({
                problems: query.startsWith("mutation")
                    ? [{
                        location: "/query",
                        code: "QUERY_NOT_A_QUERY",
                        message: "Only a query can be used in a widget.",
                        line: 1,
                        column: 1,
                    }]
                    : [],
            }),
        })
        renderDesigner()

        // No problem to start with
        await waitFor(() => expect(screen.getByTestId("widget-designer-publish")).toBeEnabled())

        fireEvent.change(
            screen.getByTestId("ace-widget-designer-query"),
            {target: {value: "mutation Delete { deleteProject(input: {id: 1}) { errors { message } } }"}}
        )

        const problems = await screen.findByTestId("widget-designer-problems-query")
        expect(problems).toHaveTextContent("Only a query can be used in a widget.")
        expect(screen.getByTestId("widget-designer-tab-query")).toHaveTextContent("1")
        expect(screen.getByTestId("widget-designer-tab-view")).not.toHaveTextContent("1")
        expect(screen.getByTestId("widget-designer-publish")).toBeDisabled()

        // ... and the mutation never runs for the preview
        expect(await screen.findByTestId("widget-designer-preview-refused")).toBeInTheDocument()

        // Refreshed as the author edits
        fireEvent.change(
            screen.getByTestId("ace-widget-designer-query"),
            {target: {value: "query Projects { projects { id } }"}}
        )
        await waitFor(() => expect(screen.queryByTestId("widget-designer-problems-query")).not.toBeInTheDocument())
        await waitFor(() => expect(screen.getByTestId("widget-designer-publish")).toBeEnabled())
    })

    it("shows a problem of the name in the header", async () => {
        mockGraphQL({
            widgetDefinitionValidation: () => ({
                problems: [{location: "/name", code: "NAME_REQUIRED", message: "A widget definition needs a name to be published."}],
            }),
        })
        renderDesigner({draft: draft({name: ""})})

        expect(await screen.findByTestId("widget-designer-problems-header"))
            .toHaveTextContent("A widget definition needs a name to be published.")
        expect(screen.getByTestId("widget-designer-publish")).toBeDisabled()
    })

    it("has the Blocks tab before the View tab", () => {
        mockGraphQL()
        renderDesigner()
        expect(screen.getAllByRole("tab").map(it => it.textContent)).toEqual(["Query", "Variables", "Blocks", "View"])
    })

    it("edits the view in the Blocks tab, rewriting the JSON of the View tab, and saves it", async () => {
        const sent = mockGraphQL()
        renderDesigner()

        fireEvent.click(screen.getByRole("tab", {name: "Blocks"}))
        // The form comes from the schema of the views
        fireEvent.click(await screen.findByTestId("widget-designer-outline-node-blocks.0"))
        // ... and shows what a binding resolves to in the result of the preview
        await waitFor(() => expect(screen.getByTestId("widget-designer-option-value-binding-resolved")).toHaveTextContent("3"))

        fireEvent.change(screen.getByTestId("widget-designer-option-title-literal"), {target: {value: "All the projects"}})

        const expected = view("All the projects")
        expect(screen.getByTestId("ace-widget-designer-view")).toHaveValue(JSON.stringify(expected, null, 2))
        await waitFor(() => expect(lastOf(sent, "saveWidgetDefinitionDraft")?.variables?.view).toEqual(expected))
    })

    it("makes the Blocks tab read-only while the View tab is not JSON", async () => {
        mockGraphQL()
        renderDesigner()
        fireEvent.change(screen.getByTestId("ace-widget-designer-view"), {target: {value: '{"version": 1,'}})
        fireEvent.click(screen.getByRole("tab", {name: "Blocks"}))
        expect(await screen.findByTestId("widget-designer-blocks-invalid")).toBeInTheDocument()
    })

    it("keeps the last view which was JSON while the author writes one which is not", async () => {
        const sent = mockGraphQL()
        renderDesigner()

        fireEvent.click(screen.getByRole("tab", {name: /View/}))
        fireEvent.change(await screen.findByTestId("ace-widget-designer-view"), {target: {value: '{"version": 1,'}})

        expect(await screen.findByTestId("widget-designer-problems-view")).toHaveTextContent("The view is not JSON")
        expect(screen.getByTestId("widget-designer-publish")).toBeDisabled()

        fireEvent.change(screen.getByTestId("widget-designer-name"), {target: {value: "Renamed"}})
        await waitFor(() => expect(lastOf(sent, "saveWidgetDefinitionDraft")?.variables.name).toEqual("Renamed"))
        expect(lastOf(sent, "saveWidgetDefinitionDraft").variables.view).toEqual(view("How many projects"))
    })

    it("publishes the draft once its last change is saved", async () => {
        const sent = mockGraphQL()
        const onPublished = renderDesigner({saveDelay: 60000})

        await waitFor(() => expect(screen.getByTestId("widget-designer-publish")).toBeEnabled())
        fireEvent.change(screen.getByTestId("widget-designer-name"), {target: {value: "All projects"}})
        fireEvent.click(screen.getByTestId("widget-designer-publish"))

        await waitFor(() => expect(onPublished).toHaveBeenCalledWith(
            {id: "d-1", name: "Projects", scope: "PRIVATE", state: "PUBLISHED"}
        ))
        const operations = sent.map(it => it.operation).filter(it => it !== "preview" && it !== "widgetDefinitionValidation" && it !== "widgetViewSchema")
        expect(operations).toEqual(["saveWidgetDefinitionDraft", "publishWidgetDefinition"])
        expect(lastOf(sent, "saveWidgetDefinitionDraft").variables.name).toEqual("All projects")
        expect(lastOf(sent, "publishWidgetDefinition").variables).toEqual({id: "d-1"})
        // Private unless asked otherwise
        expect(lastOf(sent, "shareWidgetDefinition")).toBeUndefined()
    })

    it("shows the problems a publication was refused for", async () => {
        mockGraphQL({
            publishWidgetDefinition: () => ({
                widgetDefinition: null,
                errors: [{message: "The widget definition cannot be published, it has 1 problem(s)"}],
                problems: [{location: "/view", code: "VIEW_REQUIRED", message: "A widget definition needs a view."}],
            }),
        })
        const onPublished = renderDesigner()

        await waitFor(() => expect(screen.getByTestId("widget-designer-publish")).toBeEnabled())
        fireEvent.click(screen.getByTestId("widget-designer-publish"))

        expect(await screen.findByTestId("widget-designer-tab-view")).toHaveTextContent("1")
        expect(onPublished).not.toHaveBeenCalled()
    })

    it("shows why a publication was refused, as the server words it", async () => {
        mockGraphQL({
            publishWidgetDefinition: () => ({
                widgetDefinition: null,
                errors: [{message: "Widget definition with the same name already exists: Projects"}],
                problems: null,
            }),
        })
        const onPublished = renderDesigner()

        await waitFor(() => expect(screen.getByTestId("widget-designer-publish")).toBeEnabled())
        fireEvent.click(screen.getByTestId("widget-designer-publish"))

        expect(await screen.findByTestId("widget-designer-publication-refused"))
            .toHaveTextContent("Widget definition with the same name already exists: Projects")
        expect(onPublished).not.toHaveBeenCalled()
    })

    describe("the scope", () => {

        it("is private and cannot be changed by who cannot share", async () => {
            mockGraphQL()
            renderDesigner({canShare: false})
            expect(screen.getByTestId("widget-designer-scope")).toHaveTextContent("Private")
            expect(screen.getByTestId("widget-designer-scope").querySelector("input")).toBeDisabled()
        })

        it("shares the definition once published, when the author chose so", async () => {
            const sent = mockGraphQL()
            const onPublished = renderDesigner({canShare: true})

            fireEvent.mouseDown(screen.getByTestId("widget-designer-scope").querySelector(".ant-select-selector, .ant-select"))
            fireEvent.click(await screen.findByTitle("Shared"))

            await waitFor(() => expect(screen.getByTestId("widget-designer-publish")).toBeEnabled())
            fireEvent.click(screen.getByTestId("widget-designer-publish"))

            await waitFor(() => expect(onPublished).toHaveBeenCalled())
            expect(lastOf(sent, "shareWidgetDefinition").variables).toEqual({id: "d-1"})
        })

        it("stays shared for a draft opened on a shared definition", async () => {
            const sent = mockGraphQL({
                publishWidgetDefinition: () => ({
                    widgetDefinition: {id: "p-1", name: "Projects", scope: "SHARED", state: "PUBLISHED"},
                    errors: null,
                    problems: null,
                }),
            })
            const onPublished = renderDesigner({
                draft: draft({draftOf: "p-1"}),
                published: {id: "p-1", name: "Projects", scope: "SHARED", authorizations: {edit: true, share: false}},
                canShare: true,
            })
            expect(screen.getByTestId("widget-designer-scope")).toHaveTextContent("Shared")
            expect(screen.getByTestId("widget-designer-scope").querySelector("input")).toBeDisabled()

            await waitFor(() => expect(screen.getByTestId("widget-designer-publish")).toBeEnabled())
            fireEvent.click(screen.getByTestId("widget-designer-publish"))
            await waitFor(() => expect(onPublished).toHaveBeenCalled())
            // Already shared: nothing to share
            expect(lastOf(sent, "shareWidgetDefinition")).toBeUndefined()
        })
    })

    describe("the variables", () => {

        it("are declared in their tab, and get a sample value in the preview", async () => {
            const sent = mockGraphQL()
            renderDesigner({
                draft: draft({query: "query Projects($pattern: String) { projects(pattern: $pattern) { id } }"}),
            })

            fireEvent.click(screen.getByRole("tab", {name: /Variables/}))
            fireEvent.click(await screen.findByTestId("widget-designer-variable-add"))
            fireEvent.change(screen.getByTestId("widget-designer-variable-0-name"), {target: {value: "pattern"}})
            fireEvent.change(screen.getByTestId("widget-designer-variable-0-label"), {target: {value: "Pattern"}})

            await waitFor(() => expect(lastOf(sent, "saveWidgetDefinitionDraft")?.variables.variables).toEqual([
                {name: "pattern", label: "Pattern", type: "STRING", required: false, default: null, choices: null, targets: null},
            ]))

            // The preview asks for a sample value, and runs the query with it
            const values = await screen.findByTestId("widget-designer-preview-values")
            fireEvent.change(within(values).getByTestId("widget-variable-pattern"), {target: {value: "yon"}})
            await waitFor(() => expect(lastOf(sent, "preview").variables).toEqual({pattern: "yon"}))
        })

        it("can be removed", async () => {
            const sent = mockGraphQL()
            renderDesigner({
                draft: draft({
                    variables: [
                        {name: "pattern", label: "Pattern", type: "STRING", required: false, default: null, choices: null, targets: null},
                    ],
                }),
            })
            fireEvent.click(screen.getByRole("tab", {name: /Variables/}))
            fireEvent.click(await screen.findByTestId("widget-designer-variable-0-remove"))
            await waitFor(() => expect(lastOf(sent, "saveWidgetDefinitionDraft")?.variables.variables).toEqual([]))
        })
    })

    describe("the padding of the preview", () => {

        // The card of the preview pads nothing by itself: the view does, as on a dashboard
        const cardBody = () => screen.getByTestId("widget-designer-preview-widget").querySelector(".ant-card-body")

        it("is the one of a dashboard by default", async () => {
            mockGraphQL()
            renderDesigner()

            const preview = screen.getByTestId("widget-designer-preview-widget")
            expect(await within(preview).findByTestId("view")).toHaveStyle({padding: "16px"})
            expect(cardBody()).toHaveStyle({padding: "0px"})
        })

        it("is none when the view says so", async () => {
            mockGraphQL()
            renderDesigner({draft: draft({view: {...view("How many projects"), padding: false}})})

            const preview = screen.getByTestId("widget-designer-preview-widget")
            expect(await within(preview).findByTestId("view")).toHaveStyle({padding: "0px"})
            expect(cardBody()).toHaveStyle({padding: "0px"})
        })
    })

    it("shows the raw result of the query when asked", async () => {
        mockGraphQL()
        renderDesigner()

        expect(screen.queryByTestId("widget-designer-preview-raw-result")).not.toBeInTheDocument()
        fireEvent.click(screen.getByTestId("widget-designer-preview-raw"))
        const raw = await screen.findByTestId("widget-designer-preview-raw-result")
        await waitFor(() => expect(within(raw).getByTestId("ace-display").value).toContain('"projects"'))
    })

    it("has no conversation when the user may not use the assistant", async () => {
        mockGraphQL()
        renderDesigner()
        expect(await screen.findByTestId("widget-designer")).toBeInTheDocument()
        expect(screen.queryByTestId("widget-designer-conversation")).not.toBeInTheDocument()
        expect(screen.queryByTestId("assistant")).not.toBeInTheDocument()
    })

    it("loads a proposal the user accepts into the editor and saves the draft", async () => {
        const sent = mockGraphQL()
        renderDesigner({}, {authorizations: {assistant: {use: true}}})

        const assistant = within(screen.getByTestId("widget-designer-conversation")).getByTestId("assistant")
        expect(assistant).toHaveTextContent("d-1")
        fireEvent.click(assistant)

        await waitFor(() => expect(screen.getByTestId("ace-widget-designer-query")).toHaveValue("query Accepted { projects { id } }"))
        await waitFor(() => expect(lastOf(sent, "saveWidgetDefinitionDraft")?.variables?.query).toEqual("query Accepted { projects { id } }"))
        // The name and the description stay the user's
        expect(lastOf(sent, "saveWidgetDefinitionDraft").variables.name).toEqual("Projects")
        expect(lastOf(sent, "saveWidgetDefinitionDraft").variables.view.blocks[0].options.title).toEqual("Accepted")
    })
})
