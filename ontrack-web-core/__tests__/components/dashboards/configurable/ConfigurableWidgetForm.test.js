import React, {useRef} from "react";
import {act, fireEvent, render, screen} from "@testing-library/react";
import '@testing-library/jest-dom';
import {Form} from "antd";
import ConfigurableWidgetForm from "@components/widgets/home/ConfigurableWidgetForm";
import {DashboardWidgetCellContext} from "@components/dashboards/DashboardWidgetCellContextProvider";

jest.mock("next-auth/react", () => ({
    signOut: jest.fn(),
}))

// antd's Form asks for the breakpoints of the screen, which jsdom does not have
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

const definition = {
    id: "d-1",
    name: "Projects like",
    description: "Projects whose name matches",
    state: "PUBLISHED",
    query: "query Projects($pattern: String) { projects(pattern: $pattern) { name } }",
    variables: [
        {name: "pattern", label: "Pattern", type: "STRING", required: true, default: null},
        {name: "active", label: "Active only", type: "BOOLEAN", required: false, default: null},
        {name: "period", label: "Period", type: "CHOICE", required: false, default: "week", choices: ["day", "week"]},
    ],
    view: {version: 1, blocks: []},
}

const mockDefinition = (widgetDefinition) => {
    global.fetch = jest.fn(async () => ({ok: true, status: 200, json: async () => ({widgetDefinition})}))
}

/**
 * The form in the cell of a widget, as `DashboardWidgetCellContextProvider` hosts it: `save`
 * validates the form and gives the configuration which would be stored.
 */
const renderForm = (config) => {
    const cell = {}

    function Cell() {
        const [form] = Form.useForm()
        const onReceivingValues = useRef(undefined)
        cell.save = async () => {
            const values = await form.validateFields()
            return onReceivingValues.current ? onReceivingValues.current(values) : values
        }
        const context = {
            widgetEditionForm: form,
            onReceivingValuesHandler: (fn) => {
                onReceivingValues.current = fn
            },
        }
        return (
            <DashboardWidgetCellContext.Provider value={context}>
                <ConfigurableWidgetForm {...config}/>
            </DashboardWidgetCellContext.Provider>
        )
    }

    render(<Cell/>)
    return cell
}

describe("ConfigurableWidgetForm", () => {

    beforeEach(() => {
        jest.spyOn(console, "warn").mockImplementation(() => {
        })
        jest.spyOn(console, "error").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
        delete global.fetch
    })

    it("has one input per variable of the definition and stores one value per variable", async () => {
        mockDefinition(definition)
        // The cell was configured before "period" was added and "old" removed
        const cell = renderForm({definition: "d-1", variables: {pattern: "yon", active: true, old: "x"}})

        const pattern = await screen.findByTestId("widget-variable-pattern")
        expect(pattern).toHaveValue("yon")
        expect(screen.getByText("Pattern")).toBeInTheDocument()
        expect(screen.getByTestId("widget-variable-active")).toBeChecked()
        expect(screen.getByText("Period")).toBeInTheDocument()

        fireEvent.change(pattern, {target: {value: "track"}})
        fireEvent.click(screen.getByTestId("widget-variable-active"))

        let stored
        await act(async () => {
            stored = await cell.save()
        })
        expect(stored).toEqual({
            definition: "d-1",
            variables: {
                pattern: "track",
                active: false,
                // The default of the variable which was added
                period: "week",
            },
        })
    })

    it("refuses a required variable without a value", async () => {
        mockDefinition(definition)
        const cell = renderForm({definition: "d-1", variables: {pattern: null, active: null, period: null}})
        await screen.findByTestId("widget-variable-pattern")

        let refused
        await act(async () => {
            refused = await cell.save().then(() => false, () => true)
        })
        expect(refused).toBe(true)
        expect(await screen.findByText("Pattern is required.")).toBeInTheDocument()
    })

    it("shows a notice and keeps the configuration when the definition cannot be seen", async () => {
        mockDefinition(null)
        const config = {definition: "d-1", variables: {pattern: "yon"}}
        const cell = renderForm(config)

        expect(await screen.findByTestId("widget-definition-unavailable")).toBeInTheDocument()
        let stored
        await act(async () => {
            stored = await cell.save()
        })
        expect(stored).toEqual(config)
    })
})
