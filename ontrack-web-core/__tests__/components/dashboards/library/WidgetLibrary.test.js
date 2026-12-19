import React from "react";
import {fireEvent, render, screen, waitFor, within} from "@testing-library/react";
import '@testing-library/jest-dom';
import WidgetLibrary from "@components/dashboards/library/WidgetLibrary";

jest.mock("next-auth/react", () => ({
    signOut: jest.fn(),
}))

// antd's Table asks for the media queries of its responsive columns, which jsdom does not answer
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

const all = {edit: true, share: true, delete: true}
const none = {edit: false, share: false, delete: false}

const definition = (fields) => ({
    description: "",
    scope: "PRIVATE",
    state: "PUBLISHED",
    draftOf: null,
    draft: null,
    owner: {id: 1, fullName: "Ada Lovelace"},
    authorizations: none,
    ...fields,
})

const library = () => [
    definition({
        id: "p-1",
        name: "Builds",
        description: "Last builds of a branch",
        scope: "SHARED",
        owner: {id: 2, fullName: "Grace Hopper"},
    }),
    definition({id: "d-1", name: "Builds v2", state: "DRAFT", draftOf: "p-1", authorizations: {...all, share: false}}),
    definition({id: "d-2", name: "Brand new", state: "DRAFT", authorizations: {...all, share: false}}),
    definition({id: "p-2", name: "Promotions", authorizations: all, draft: {id: "d-9"}}),
    definition({id: "p-3", name: "Orphaned", scope: "SHARED", owner: null}),
]

/**
 * The GraphQL proxy, as the browser calls it: the list is answered with `definitions`, and a
 * mutation with what `mutations` gives for its name.
 *
 * @return The mutations which were sent
 */
const mockGraphQL = ({definitions, mutations = {}}) => {
    const sent = []
    global.fetch = jest.fn(async (url, {body}) => {
        const request = JSON.parse(body)
        const mutation = Object.keys(mutations).find(name => request.query.includes(`${name}(`))
        if (mutation) {
            sent.push({mutation, variables: request.variables})
            const answer = mutations[mutation](request.variables)
            if (answer.error) {
                return {
                    ok: false,
                    status: 500,
                    json: async () => ({error: {response: {errors: [{message: answer.error}]}}}),
                }
            }
            return {ok: true, status: 200, json: async () => ({[mutation]: answer})}
        }
        return {ok: true, status: 200, json: async () => ({widgetDefinitions: definitions()})}
    })
    return sent
}

const row = async (name) => (await screen.findByText(name)).closest("tr")

describe("WidgetLibrary", () => {

    beforeEach(() => {
        jest.spyOn(console, "error").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
        delete global.fetch
    })

    it("lists the published definitions with their description, scope and owner", async () => {
        mockGraphQL({definitions: library})
        render(<WidgetLibrary/>)

        const published = within(await screen.findByTestId("widget-library-definitions"))
        const builds = within((await published.findByText("Builds")).closest("tr"))
        expect(builds.getByText("Last builds of a branch")).toBeInTheDocument()
        expect(builds.getByText("Shared")).toBeInTheDocument()
        expect(builds.getByText("Grace Hopper")).toBeInTheDocument()

        const promotions = within(published.getByText("Promotions").closest("tr"))
        expect(promotions.getByText("Private")).toBeInTheDocument()
        expect(promotions.getByText("Ada Lovelace")).toBeInTheDocument()
        // The user has a draft opened on it
        expect(promotions.getByText("Draft in progress")).toBeInTheDocument()

        // An owner whose account is gone
        expect(within(published.getByText("Orphaned").closest("tr")).getByText("Unknown")).toBeInTheDocument()

        // The drafts are not among them
        expect(published.queryByText("Brand new")).not.toBeInTheDocument()
    })

    it("lists the drafts of the user, each saying whether it is new or opened on a published definition", async () => {
        mockGraphQL({definitions: library})
        render(<WidgetLibrary/>)

        const drafts = within(await screen.findByTestId("widget-library-drafts"))
        expect(within((await drafts.findByText("Brand new")).closest("tr")).getByText("New definition"))
            .toBeInTheDocument()
        expect(within(drafts.getByText("Builds v2").closest("tr")).getByText('Changes to "Builds"'))
            .toBeInTheDocument()
        expect(drafts.queryByText("Promotions")).not.toBeInTheDocument()
    })

    it("offers the actions the authorizations of each definition give", async () => {
        mockGraphQL({definitions: library})
        render(<WidgetLibrary/>)

        await row("Promotions")
        expect(screen.getByTestId("widget-definition-share-p-2")).toBeInTheDocument()
        expect(screen.getByTestId("widget-definition-delete-p-2")).toBeInTheDocument()
        // Nothing on the shared definition of somebody else
        expect(screen.queryByTestId("widget-definition-share-p-1")).not.toBeInTheDocument()
        expect(screen.queryByTestId("widget-definition-delete-p-1")).not.toBeInTheDocument()
        // A draft is deleted, never shared
        expect(screen.queryByTestId("widget-definition-share-d-2")).not.toBeInTheDocument()
        expect(screen.getByTestId("widget-definition-delete-d-2")).toBeInTheDocument()
    })

    it("opens the designer on a definition or on a draft the user can edit", async () => {
        mockGraphQL({definitions: library})
        render(<WidgetLibrary/>)

        await row("Promotions")
        // A published definition: the designer opens its draft
        expect(screen.getByTestId("widget-definition-edit-p-2"))
            .toHaveAttribute("href", "/core/dashboards/widget-designer/p-2")
        expect(screen.getByRole("link", {name: "Edit the widget definition Promotions"})).toBeInTheDocument()
        // A draft: the designer opens it
        expect(screen.getByTestId("widget-definition-edit-d-2"))
            .toHaveAttribute("href", "/core/dashboards/widget-designer/d-2")
        expect(screen.getByRole("link", {name: "Edit the draft Brand new"})).toBeInTheDocument()
        // Nothing on a definition the user cannot edit
        expect(screen.queryByTestId("widget-definition-edit-p-1")).not.toBeInTheDocument()
    })

    it("shares a definition once confirmed, saying that it cannot be undone, and reloads the list", async () => {
        let definitions = library()
        const sent = mockGraphQL({
            definitions: () => definitions,
            mutations: {
                shareWidgetDefinition: () => {
                    definitions = definitions.map(it => it.id === "p-2" ? {...it, scope: "SHARED"} : it)
                    return {errors: []}
                },
            },
        })
        render(<WidgetLibrary/>)

        await row("Promotions")
        fireEvent.click(screen.getByTestId("widget-definition-share-p-2"))
        const confirmation = await screen.findByTestId("share-widget-definition-confirmation")
        expect(confirmation).toHaveTextContent('The "Promotions" widget definition will be visible to all users')
        expect(confirmation).toHaveTextContent("Sharing cannot be undone")
        expect(sent).toEqual([])

        fireEvent.click(screen.getByRole("button", {name: "Share the widget definition"}))
        await waitFor(() => expect(sent).toEqual([{mutation: "shareWidgetDefinition", variables: {id: "p-2"}}]))
        await waitFor(async () => expect(within(await row("Promotions")).getByText("Shared")).toBeInTheDocument())
    })

    it("shows the message of the server when sharing is refused", async () => {
        mockGraphQL({
            definitions: library,
            mutations: {
                shareWidgetDefinition: () => ({
                    errors: [{message: "Widget definition with the same name already exists: Promotions"}],
                }),
            },
        })
        render(<WidgetLibrary/>)

        await row("Promotions")
        fireEvent.click(screen.getByTestId("widget-definition-share-p-2"))
        fireEvent.click(await screen.findByRole("button", {name: "Share the widget definition"}))
        expect(await screen.findByText("Widget definition with the same name already exists: Promotions"))
            .toBeInTheDocument()
    })

    it("deletes a definition once confirmed and reloads the list", async () => {
        let definitions = library()
        const sent = mockGraphQL({
            definitions: () => definitions,
            mutations: {
                deleteWidgetDefinition: ({id}) => {
                    definitions = definitions.filter(it => it.id !== id)
                    return {errors: []}
                },
            },
        })
        render(<WidgetLibrary/>)

        await row("Brand new")
        fireEvent.click(screen.getByTestId("widget-definition-delete-d-2"))
        expect(await screen.findByText('Do you really want to delete the "Brand new" draft?')).toBeInTheDocument()
        fireEvent.click(screen.getByRole("button", {name: "Delete"}))

        await waitFor(() => expect(sent).toEqual([{mutation: "deleteWidgetDefinition", variables: {id: "d-2"}}]))
        await waitFor(() => expect(screen.queryByText("Brand new")).not.toBeInTheDocument())
    })

    it("shows the message of the server when a definition in use is not deleted", async () => {
        const refusal = 'The widget definition "Promotions" cannot be deleted: it is used by 2 dashboards.'
        mockGraphQL({
            definitions: library,
            mutations: {
                deleteWidgetDefinition: () => ({
                    errors: [{
                        message: refusal,
                        exception: "net.nemerosa.ontrack.model.dashboards.WidgetDefinitionInUseException",
                    }],
                }),
            },
        })
        render(<WidgetLibrary/>)

        await row("Promotions")
        fireEvent.click(screen.getByTestId("widget-definition-delete-p-2"))
        fireEvent.click(await screen.findByRole("button", {name: "Delete"}))

        expect(await screen.findByText(refusal)).toBeInTheDocument()
        // The definition is still listed
        expect(screen.getByText("Promotions")).toBeInTheDocument()
    })

    it("shows the message of the server when the deletion is forbidden", async () => {
        mockGraphQL({
            definitions: library,
            mutations: {
                deleteWidgetDefinition: () => ({error: "Not allowed to delete the widget definition p-2"}),
            },
        })
        render(<WidgetLibrary/>)

        await row("Promotions")
        fireEvent.click(screen.getByTestId("widget-definition-delete-p-2"))
        fireEvent.click(await screen.findByRole("button", {name: "Delete"}))

        expect(await screen.findByText("Not allowed to delete the widget definition p-2")).toBeInTheDocument()
    })

    it("says so when there is nothing", async () => {
        mockGraphQL({definitions: () => []})
        render(<WidgetLibrary/>)

        expect(await screen.findByText("No widget definition yet.")).toBeInTheDocument()
        expect(await screen.findByText("You have no draft.")).toBeInTheDocument()
    })

})
