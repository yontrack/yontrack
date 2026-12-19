import React from "react";
import {render, screen, waitFor} from "@testing-library/react";
import '@testing-library/jest-dom';
import {WidgetDesignerContent} from "@components/dashboards/designer/WidgetDesignerView";
import {UserContext} from "@components/providers/UserProvider";

jest.mock("next-auth/react", () => ({
    signOut: jest.fn(),
}))

const mockRouter = {replace: jest.fn(), push: jest.fn()}
jest.mock("next/router", () => ({
    useRouter: () => mockRouter,
}))

// The designer itself has its own tests: here, what it is given
jest.mock("../../../../components/dashboards/designer/WidgetDesigner", () => ({
    __esModule: true,
    default: ({draft, published, canShare, onPublished}) => {
        const React = require("react")
        return React.createElement(
            "button",
            {
                "data-testid": "designer",
                onClick: () => onPublished({id: published?.id ?? draft.id, name: draft.name, scope: "PRIVATE", state: "PUBLISHED"}),
            },
            `${draft.id}|${published?.id ?? "new"}|${canShare ? "can share" : "cannot share"}`
        )
    },
}))

const definition = (fields) => ({
    name: "Projects",
    description: "",
    scope: "PRIVATE",
    state: "DRAFT",
    draftOf: null,
    query: "{ projects { id } }",
    variables: [],
    view: {version: 1, blocks: []},
    authorizations: {edit: true, share: false},
    ...fields,
})

/**
 * The GraphQL proxy, as the browser calls it.
 *
 * @param definitions What `widgetDefinition(id)` answers, by ID
 * @param mutations What each mutation answers, by name
 * @return The mutations which were sent
 */
const mockGraphQL = ({definitions = {}, mutations = {}}) => {
    const sent = []
    global.fetch = jest.fn(async (url, {body}) => {
        const request = JSON.parse(body)
        const mutation = Object.keys(mutations).find(name => request.query.includes(`${name}(`))
        if (mutation) {
            sent.push({mutation, variables: request.variables})
            return {ok: true, status: 200, json: async () => ({[mutation]: mutations[mutation](request.variables)})}
        }
        return {
            ok: true,
            status: 200,
            json: async () => ({widgetDefinition: definitions[request.variables.id] ?? null}),
        }
    })
    return sent
}

const renderContent = ({id, dashboard, user = {authorizations: {dashboard: {edit: true, share: true}}}}) => render(
    <UserContext.Provider value={user}>
        <WidgetDesignerContent id={id} dashboard={dashboard}/>
    </UserContext.Provider>
)

describe("WidgetDesignerContent", () => {

    beforeEach(() => {
        mockRouter.replace.mockReset()
        mockRouter.push.mockReset()
        jest.spyOn(console, "error").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
    })

    it("opened on nothing, creates a draft and takes its address", async () => {
        const sent = mockGraphQL({
            mutations: {
                createWidgetDefinitionDraft: () => ({errors: null, widgetDefinition: definition({id: "d-new", name: ""})}),
            },
        })
        renderContent({})

        expect(await screen.findByTestId("designer")).toHaveTextContent("d-new|new|can share")
        expect(sent).toHaveLength(1)
        expect(sent[0].variables.name).toEqual("")
        // Something which runs to start from
        expect(sent[0].variables.query).toContain("projects")
        expect(sent[0].variables.view.version).toEqual(1)
        // Coming back to the page comes back to the draft, never to another new one
        expect(mockRouter.replace).toHaveBeenCalledWith("/core/dashboards/widget-designer/d-new")
    })

    it("opened on a draft, edits that draft", async () => {
        const sent = mockGraphQL({definitions: {"d-1": definition({id: "d-1"})}})
        renderContent({id: "d-1"})

        expect(await screen.findByTestId("designer")).toHaveTextContent("d-1|new|can share")
        expect(sent).toHaveLength(0)
        expect(mockRouter.replace).not.toHaveBeenCalled()
    })

    it("opened on a draft of a published definition, knows that definition", async () => {
        mockGraphQL({
            definitions: {
                "d-1": definition({id: "d-1", draftOf: "p-1"}),
                "p-1": definition({id: "p-1", state: "PUBLISHED"}),
            },
        })
        renderContent({id: "d-1"})
        expect(await screen.findByTestId("designer")).toHaveTextContent("d-1|p-1|can share")
    })

    it("opened on a published definition, opens its draft and takes the address of the draft", async () => {
        const sent = mockGraphQL({
            definitions: {"p-1": definition({id: "p-1", state: "PUBLISHED"})},
            mutations: {
                openWidgetDefinitionDraft: () => ({errors: null, widgetDefinition: definition({id: "d-2", draftOf: "p-1"})}),
            },
        })
        renderContent({id: "p-1", dashboard: "dash-1"})

        expect(await screen.findByTestId("designer")).toHaveTextContent("d-2|p-1|can share")
        expect(sent).toEqual([{mutation: "openWidgetDefinitionDraft", variables: {id: "p-1"}}])
        // ... keeping where to go back to
        expect(mockRouter.replace).toHaveBeenCalledWith("/core/dashboards/widget-designer/d-2?dashboard=dash-1")
    })

    it("shows why a draft could not be opened, as the server words it", async () => {
        mockGraphQL({
            definitions: {"p-1": definition({id: "p-1", state: "PUBLISHED"})},
            mutations: {
                openWidgetDefinitionDraft: () => ({
                    errors: [{message: "Another user is already editing the widget definition p-1."}],
                    widgetDefinition: null,
                }),
            },
        })
        renderContent({id: "p-1"})

        expect(await screen.findByTestId("widget-designer-refused"))
            .toHaveTextContent("Another user is already editing the widget definition p-1.")
        expect(screen.queryByTestId("designer")).not.toBeInTheDocument()
    })

    it("tells when there is no such definition for the user", async () => {
        mockGraphQL({})
        renderContent({id: "gone"})
        expect(await screen.findByTestId("widget-designer-not-found")).toBeInTheDocument()
    })

    it("is for who can edit dashboards: nothing is created for anybody else", async () => {
        const sent = mockGraphQL({
            mutations: {
                createWidgetDefinitionDraft: () => ({errors: null, widgetDefinition: definition({id: "d-new"})}),
            },
        })
        renderContent({user: {authorizations: {dashboard: {edit: false}}}})

        expect(await screen.findByTestId("widget-designer-not-allowed")).toBeInTheDocument()
        expect(sent).toHaveLength(0)
    })

    it("who cannot share is told so", async () => {
        mockGraphQL({definitions: {"d-1": definition({id: "d-1"})}})
        renderContent({id: "d-1", user: {authorizations: {dashboard: {edit: true, share: false}}}})
        expect(await screen.findByTestId("designer")).toHaveTextContent("d-1|new|cannot share")
    })

    describe("once published", () => {

        it("goes back to the widget library", async () => {
            mockGraphQL({definitions: {"d-1": definition({id: "d-1"})}})
            renderContent({id: "d-1"})
            ;(await screen.findByTestId("designer")).click()
            await waitFor(() => expect(mockRouter.push).toHaveBeenCalledWith("/core/dashboards/widget-library"))
        })

        it("goes back to the dashboard it was created from, with the definition to place on it", async () => {
            mockGraphQL({definitions: {"d-1": definition({id: "d-1"})}})
            renderContent({id: "d-1", dashboard: "dash-1"})
            ;(await screen.findByTestId("designer")).click()
            await waitFor(() => expect(mockRouter.push).toHaveBeenCalledWith("/?dashboard=dash-1&addWidgetDefinition=d-1"))
        })
    })
})
