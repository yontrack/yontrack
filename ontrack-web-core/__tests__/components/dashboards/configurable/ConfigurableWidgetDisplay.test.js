import React from "react";
import {render, screen, waitFor} from "@testing-library/react";
import '@testing-library/jest-dom';
import ConfigurableWidget from "@components/widgets/home/ConfigurableWidget";
import {DashboardWidgetCellContext} from "@components/dashboards/DashboardWidgetCellContextProvider";
import {selectableWidgets} from "@components/dashboards/WidgetSelectionDialog";

jest.mock("next-auth/react", () => ({
    signOut: jest.fn(),
}))

const definition = {
    id: "d-1",
    name: "Projects like",
    description: "Projects whose name matches",
    state: "PUBLISHED",
    query: "query Projects($pattern: String) { projects(pattern: $pattern) { name } }",
    variables: [
        {name: "pattern", label: "Pattern", type: "STRING", required: false, default: null, choices: null, targets: null},
    ],
    view: {
        version: 1,
        blocks: [
            {type: "Text", options: {content: ["First project: ", {"$path": "/projects/0/name"}]}},
        ],
    },
}

/**
 * The GraphQL proxy, as the browser calls it: the definition is answered by `widgetDefinition`,
 * anything else by `answer`.
 *
 * @return The requests which were not the one of the definition: the queries the widget ran
 */
const mockGraphQL = ({widgetDefinition, answer = () => ({})}) => {
    const ran = []
    global.fetch = jest.fn(async (url, {body}) => {
        const request = JSON.parse(body)
        let json
        if (request.query.includes("widgetDefinition(id: $id)")) {
            json = {widgetDefinition}
        } else {
            ran.push(request)
            const answered = answer(request)
            if (answered.error) {
                return {
                    ok: false,
                    status: 500,
                    json: async () => ({error: {response: {errors: [{message: answered.error}]}}}),
                }
            }
            json = answered
        }
        return {ok: true, status: 200, json: async () => json}
    })
    return ran
}

const renderWidget = (config) => {
    const setTitle = jest.fn()
    render(
        <DashboardWidgetCellContext.Provider value={{setTitle}}>
            <ConfigurableWidget {...config}/>
        </DashboardWidgetCellContext.Provider>
    )
    return {setTitle}
}

describe("ConfigurableWidget", () => {

    beforeEach(() => {
        jest.spyOn(console, "error").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
        delete global.fetch
    })

    it("runs the query of its definition with the values of the cell and displays the result with its view", async () => {
        const ran = mockGraphQL({
            widgetDefinition: definition,
            answer: () => ({projects: [{name: "yontrack"}]}),
        })
        const {setTitle} = renderWidget({definition: "d-1", variables: {pattern: "yon"}})

        expect(await screen.findByText("First project: yontrack")).toBeInTheDocument()
        expect(ran).toEqual([{query: definition.query, variables: {pattern: "yon"}}])
        // The title of the cell is the name of the definition
        expect(setTitle).toHaveBeenLastCalledWith("Projects like")
    })

    it("pads its view by default", async () => {
        mockGraphQL({
            widgetDefinition: definition,
            answer: () => ({projects: [{name: "yontrack"}]}),
        })
        renderWidget({definition: "d-1", variables: {pattern: "yon"}})

        expect(await screen.findByTestId("view")).toHaveStyle({padding: "16px"})
    })

    it("pads its view when the view asks for it", async () => {
        mockGraphQL({
            widgetDefinition: {...definition, view: {...definition.view, padding: true}},
            answer: () => ({projects: [{name: "yontrack"}]}),
        })
        renderWidget({definition: "d-1", variables: {pattern: "yon"}})

        expect(await screen.findByTestId("view")).toHaveStyle({padding: "16px"})
    })

    it("does not pad its view when the view says so", async () => {
        mockGraphQL({
            widgetDefinition: {...definition, view: {...definition.view, padding: false}},
            answer: () => ({projects: [{name: "yontrack"}]}),
        })
        renderWidget({definition: "d-1", variables: {pattern: "yon"}})

        const view = await screen.findByTestId("view")
        expect(view).toHaveStyle({padding: "0px"})
        // Nothing around the view pads it either
        expect(view.parentElement).not.toHaveStyle({padding: "16px"})
    })

    it("shows a notice when the definition does not exist or cannot be seen, and runs nothing", async () => {
        const ran = mockGraphQL({widgetDefinition: null})
        renderWidget({definition: "d-1", variables: {pattern: "yon"}})

        expect(await screen.findByTestId("widget-definition-unavailable"))
            .toHaveTextContent("The definition of this widget no longer exists, or you cannot see it.")
        expect(ran).toEqual([])
    })

    it("never displays a draft", async () => {
        const ran = mockGraphQL({widgetDefinition: {...definition, state: "DRAFT"}})
        renderWidget({definition: "d-1", variables: {pattern: "yon"}})

        expect(await screen.findByTestId("widget-definition-unavailable")).toBeInTheDocument()
        expect(ran).toEqual([])
    })

    it("shows a notice when the cell has no definition", async () => {
        const ran = mockGraphQL({widgetDefinition: definition})
        renderWidget({definition: "", variables: {}})

        expect(await screen.findByTestId("widget-definition-unavailable")).toBeInTheDocument()
        expect(global.fetch).not.toHaveBeenCalled()
        expect(ran).toEqual([])
    })

    it("shows a configuration notice when the values no longer match the variables, and runs nothing", async () => {
        const ran = mockGraphQL({
            widgetDefinition: {
                ...definition,
                variables: [
                    {name: "pattern", label: "Pattern", type: "NUMBER", required: false},
                    {name: "count", label: "Count", type: "NUMBER", required: false},
                ],
            },
        })
        renderWidget({definition: "d-1", variables: {pattern: "yon", old: 1}})

        const notice = await screen.findByTestId("widget-configuration-notice")
        expect(notice).toHaveTextContent("The configuration of this widget does not match its definition.")
        expect(notice).toHaveTextContent('The value of "Pattern" is not a number.')
        expect(notice).toHaveTextContent('The variable "Count" was added to the definition.')
        expect(notice).toHaveTextContent('The value "old" is not a variable of the definition any longer.')
        expect(ran).toEqual([])
    })

    it("refuses to run a mutation", async () => {
        const ran = mockGraphQL({
            widgetDefinition: {
                ...definition,
                query: "mutation Delete($pattern: String) { deleteProject(input: {name: $pattern}) { errors { message } } }",
            },
        })
        renderWidget({definition: "d-1", variables: {pattern: "yon"}})

        const notice = await screen.findByTestId("widget-query-refused")
        expect(notice).toHaveTextContent("The query of this widget was not run.")
        expect(notice).toHaveTextContent("Only a query can run in a widget: this one is a mutation.")
        // Nothing but the definition was ever requested
        await waitFor(() => expect(global.fetch).toHaveBeenCalledTimes(1))
        expect(ran).toEqual([])
    })

    it("shows the GraphQL error of the query in the cell", async () => {
        mockGraphQL({
            widgetDefinition: definition,
            answer: () => ({error: "Field 'projects' is not what it was"}),
        })
        renderWidget({definition: "d-1", variables: {pattern: "yon"}})

        const notice = await screen.findByTestId("widget-query-error")
        expect(notice).toHaveTextContent("The query of this widget failed.")
        expect(notice).toHaveTextContent("Field 'projects' is not what it was")
    })
})

describe("the widgets which can be added to a dashboard", () => {

    it("are the built-in widgets and the published definitions, by name, without the configurable widget itself", () => {
        const widgets = selectableWidgets({
            dashboardWidgets: [
                {key: "home/Configurable", name: "Configurable widget", description: "", defaultConfig: {}, preferredHeight: 30},
                {key: "home/LastActiveProjects", name: "Last active projects", description: "", defaultConfig: {count: 10}, preferredHeight: 20},
                {key: "home/AllProjectList", name: "All projects", description: "", defaultConfig: {}, preferredHeight: 20},
            ],
            widgetDefinitions: [
                {id: "d-2", name: "Zeta", description: "Last one", variables: []},
                {id: "d-1", name: "Deliveries", description: "Per week", variables: [{name: "count", default: 5}]},
            ],
        })
        expect(widgets.map(it => it.name)).toEqual(["All projects", "Deliveries", "Last active projects", "Zeta"])
        expect(widgets[1]).toEqual({
            key: "home/Configurable",
            name: "Deliveries",
            description: "Per week",
            definitionId: "d-1",
            preferredHeight: 30,
            defaultConfig: {definition: "d-1", variables: {count: 5}},
        })
    })

    it("are none before the answer", () => {
        expect(selectableWidgets(null)).toEqual([])
        expect(selectableWidgets(undefined)).toEqual([])
    })
})
