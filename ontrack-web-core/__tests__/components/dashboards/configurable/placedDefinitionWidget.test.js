import {placedDefinitionWidget} from "@components/dashboards/configurable/configurableWidget";

describe("placedDefinitionWidget", () => {

    const dashboardWidgets = [
        {key: "home/Configurable", preferredHeight: 30},
        {key: "home/LastActiveProjects", preferredHeight: 20},
    ]

    const definition = {
        id: "d-1",
        name: "Deliveries",
        description: "Per week",
        state: "PUBLISHED",
        variables: [{name: "count", default: 5}, {name: "pattern", default: null}],
    }

    it("is the configurable widget on the definition, with the defaults of its variables, under the widgets of the dashboard", () => {
        const widget = placedDefinitionWidget({
            definition,
            dashboardWidgets,
            widgets: [
                {uuid: "a", layout: {x: 0, y: 0, w: 6, h: 10}},
                {uuid: "b", layout: {x: 6, y: 4, w: 6, h: 20}},
            ],
            uuid: "new-1",
        })
        expect(widget).toEqual({
            uuid: "new-1",
            key: "home/Configurable",
            config: {definition: "d-1", variables: {count: 5, pattern: null}},
            layout: {x: 0, y: 25, w: 12, h: 30},
        })
    })

    it("is at the top of an empty dashboard", () => {
        expect(placedDefinitionWidget({definition, dashboardWidgets, widgets: [], uuid: "new-1"}).layout)
            .toEqual({x: 0, y: 0, w: 12, h: 30})
    })

    it("is nothing for a draft, or for a definition the user does not see", () => {
        expect(placedDefinitionWidget({definition: {...definition, state: "DRAFT"}, dashboardWidgets, widgets: [], uuid: "n"}))
            .toBeNull()
        expect(placedDefinitionWidget({definition: null, dashboardWidgets, widgets: [], uuid: "n"})).toBeNull()
    })
})
