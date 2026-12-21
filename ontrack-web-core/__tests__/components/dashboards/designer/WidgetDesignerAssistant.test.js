import React from "react";
import {fireEvent, render, screen, waitFor, within} from "@testing-library/react";
import '@testing-library/jest-dom';
import WidgetDesignerAssistant from "@components/dashboards/designer/assistant/WidgetDesignerAssistant";

jest.mock("next-auth/react", () => ({
    signOut: jest.fn(),
}))

// The preview of a proposal has its own tests: here, what it is given
jest.mock("../../../../components/dashboards/designer/WidgetDesignerPreview", () => ({
    __esModule: true,
    default: ({idPrefix, view}) => {
        const React = require("react")
        return React.createElement("div", {"data-testid": idPrefix}, view?.blocks?.[0]?.options?.title)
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

const view = (title) => ({version: 1, blocks: [{type: "Stat", options: {title}}]})

const reply = (text, ...toolCalls) => ({kind: "MODEL_REPLY", text, toolCalls, inputTokens: 100, outputTokens: 50})
const results = (...list) => ({
    kind: "TOOL_RESULTS",
    toolResults: list.map(([toolCallId, name, content]) => ({toolCallId, name, content: JSON.stringify(content)})),
})

/**
 * The assistant on the server, as the GraphQL proxy answers for it: one session per draft, a turn
 * revealed one step per poll.
 */
const mockAssistant = ({models = ["m1"], turns = [], sessions = [], maxMessageLength = 4000, maxTurns = 50, failStarts = 0, failSends = 0, expired = false} = {}) => {
    const state = {sessions: [...sessions], sent: [], operations: [], started: [], used: 0, failStarts, failSends, expired}
    const budget = () => ({
        budget: 10000, used: state.used, remaining: Math.max(0, 10000 - state.used),
        exhausted: state.used >= 10000, resetsAt: "2026-12-21T00:00:00",
    })
    const node = (session, since = 0) => ({
        id: session.id, model: session.model, state: session.pending.length > 0 ? "RUNNING" : "IDLE", turns: session.turn,
        steps: session.steps.filter(it => it.number > (since ?? 0)),
    })
    const addStep = (session, fields) => {
        state.used += (fields.inputTokens ?? 0) + (fields.outputTokens ?? 0)
        session.steps.push({
            number: session.steps.length + 1, turn: session.turn, timestamp: "", text: null,
            toolCalls: [], toolResults: [], inputTokens: 0, outputTokens: 0, cap: null, ...fields,
        })
    }
    const answers = {
        DesignerAssistant: () => ({
            aiAssistant: {available: true, models, defaultModel: models[0], maxMessageLength, maxTurnsPerSession: maxTurns},
            aiAssistantDailyBudget: budget(),
            aiAssistantSessions: state.sessions.map(it => node(it)),
            aiAssistantExpiredSession: state.expired,
        }),
        DesignerAssistantStart: ({model}) => {
            state.started.push(model)
            if (state.failStarts > 0) {
                state.failStarts--
                return {startAIAssistantSession: {errors: [{message: "The assistant is busy."}], session: null}}
            }
            // A session starting forgets the expiry of the previous one
            state.expired = false
            const session = state.sessions[0] ?? {id: `s-${state.operations.length}`, model: model ?? models[0], turn: 0, steps: [], pending: []}
            if (!state.sessions.includes(session)) state.sessions.push(session)
            return {startAIAssistantSession: {errors: null, session: node(session)}}
        },
        DesignerAssistantSend: ({sessionId, text}) => {
            if (state.failSends > 0) {
                state.failSends--
                return {sendAIAssistantMessage: {errors: [{message: "The message is refused."}], session: null}}
            }
            const session = state.sessions.find(it => it.id === sessionId)
            state.sent.push(text)
            session.turn++
            addStep(session, {kind: "USER_MESSAGE", text})
            if (session.turn > maxTurns) {
                session.pending.push({kind: "CAP_REACHED", text: `This conversation has reached its limit of ${maxTurns} turns.`, cap: "TURNS_PER_SESSION"})
            } else {
                session.pending.push(...(turns[session.turn - 1] ?? [reply(`Answer ${session.turn}.`)]))
            }
            return {sendAIAssistantMessage: {errors: null, session: {...node(session), state: "RUNNING"}}}
        },
        DesignerAssistantPoll: ({id, since}) => {
            // Deleted meanwhile, as by the retention
            if (state.vanish) state.sessions = []
            const session = state.sessions.find(it => it.id === id)
            if (session?.pending.length > 0) addStep(session, session.pending.shift())
            return {aiAssistantSession: session ? node(session, since) : null, aiAssistantDailyBudget: budget()}
        },
        DesignerAssistantDelete: ({id}) => {
            state.sessions = state.sessions.filter(it => it.id !== id)
            return {deleteAIAssistantSession: {errors: null}}
        },
    }
    global.fetch = jest.fn(async (url, {body}) => {
        const request = JSON.parse(body)
        const operation = request.query.match(/(?:query|mutation)\s+(\w+)/)[1]
        state.operations.push(operation)
        return {ok: true, status: 200, json: async () => answers[operation](request.variables)}
    })
    return state
}

const renderAssistant = (props = {}) => render(
    <WidgetDesignerAssistant draftId="d-1" pollInterval={5} {...props}/>
)

const send = async (text) => {
    const input = await screen.findByTestId("widget-designer-assistant-message")
    fireEvent.change(input, {target: {value: text}})
    fireEvent.click(screen.getByTestId("widget-designer-assistant-send"))
}

const idle = () => waitFor(() => expect(screen.queryByTestId("widget-designer-assistant-running")).not.toBeInTheDocument())

describe("WidgetDesignerAssistant", () => {

    beforeEach(() => {
        window.localStorage.clear()
        jest.spyOn(console, "error").mockImplementation(() => {
        })
    })

    afterEach(() => {
        jest.restoreAllMocks()
    })

    it("goes from a message to a proposal, which is accepted, the draft being saved before the message", async () => {
        const assistant = mockAssistant({
            turns: [[
                reply("Looking.", {id: "c1", name: "widget_list_blocks", arguments: {}}),
                results(["c1", "widget_list_blocks", {blocks: []}]),
                reply(null, {id: "c2", name: "widget_propose_definition", arguments: {query: "{ x }", view: view("Bad")}}),
                results(["c2", "widget_propose_definition", {valid: false, problems: [{location: "/query", code: "Q", message: "No x"}]}]),
                reply(null, {id: "c3", name: "widget_propose_definition", arguments: {query: "{ projects { id } }", view: view("Good")}}),
                results(["c3", "widget_propose_definition", {valid: true}]),
                reply("Here it is."),
            ]],
        })
        const onAccept = jest.fn()
        const beforeSend = jest.fn(async () => {
            expect(assistant.sent).toHaveLength(0)
        })
        renderAssistant({onAccept, beforeSend})

        expect(await screen.findByTestId("widget-designer-assistant-budget")).toHaveTextContent("10,000 tokens left today")
        await waitFor(() => expect(screen.getByTestId("widget-designer-assistant-notice"))
            .toHaveTextContent("sent to the AI provider configured for Yontrack"))
        // A single model: nothing to choose
        expect(screen.queryByTestId("widget-designer-assistant-model")).not.toBeInTheDocument()
        // No session until the first message
        expect(assistant.operations).toEqual(["DesignerAssistant"])

        await send("Projects please")
        expect(await screen.findByText("Here it is.")).toBeInTheDocument()
        expect(beforeSend).toHaveBeenCalledTimes(1)
        expect(screen.getByText("Projects please")).toBeInTheDocument()
        expect(screen.getByText("Lists the blocks a view can use")).toBeInTheDocument()
        expect(screen.getByTestId("widget-designer-assistant-invalid-proposal")).toHaveTextContent("1 problem")
        expect(screen.queryByTestId("widget-designer-assistant-proposal-c2")).not.toBeInTheDocument()
        const proposal = screen.getByTestId("widget-designer-assistant-proposal-c3")
        expect(within(proposal).getByTestId("widget-designer-assistant-proposal-c3-preview")).toHaveTextContent("Good")
        await waitFor(() => expect(screen.getByTestId("widget-designer-assistant-budget")).toHaveTextContent("9,400 tokens left today"))
        expect(screen.queryByTestId("widget-designer-assistant-running")).not.toBeInTheDocument()

        fireEvent.click(within(proposal).getByTestId("widget-designer-assistant-accept"))
        expect(onAccept).toHaveBeenCalledWith({query: "{ projects { id } }", variables: [], view: view("Good")})
        expect(within(proposal).getByTestId("widget-designer-assistant-accepted")).toBeInTheDocument()
        expect(screen.queryByTestId("widget-designer-assistant-expired")).not.toBeInTheDocument()
        expect(assistant.operations.slice(0, 3)).toEqual(["DesignerAssistant", "DesignerAssistantStart", "DesignerAssistantSend"])
        expect(assistant.started).toEqual(["m1"])
    })

    it("shows the conversation of a draft which has one", async () => {
        mockAssistant({
            sessions: [{
                id: "s-old", model: "m1", turn: 1, pending: [],
                steps: [
                    {number: 1, turn: 1, kind: "USER_MESSAGE", text: "Before", toolCalls: [], toolResults: []},
                    {number: 2, turn: 1, kind: "MODEL_REPLY", text: "An old answer", toolCalls: [], toolResults: []},
                ],
            }],
        })
        renderAssistant()
        expect(await screen.findByText("An old answer")).toBeInTheDocument()
        expect(screen.queryByTestId("widget-designer-assistant-expired")).not.toBeInTheDocument()
    })

    it("says so when the conversation of the draft expired, until a new one starts with a message", async () => {
        const assistant = mockAssistant({expired: true})
        renderAssistant()
        expect(await screen.findByTestId("widget-designer-assistant-expired"))
            .toHaveTextContent("The previous conversation about this draft no longer exists")
        expect(assistant.operations).toEqual(["DesignerAssistant"])
        await send("Hello")
        expect(await screen.findByText("Answer 1.")).toBeInTheDocument()
        expect(screen.queryByTestId("widget-designer-assistant-expired")).not.toBeInTheDocument()
    })

    it("starts no session and says nothing about a draft which never had a conversation", async () => {
        const assistant = mockAssistant()
        renderAssistant()
        expect(await screen.findByTestId("widget-designer-assistant-message")).toBeInTheDocument()
        expect(screen.getByTestId("widget-designer-assistant-notice")).toBeInTheDocument()
        expect(screen.queryByTestId("widget-designer-assistant-expired")).not.toBeInTheDocument()
        expect(assistant.operations).toEqual(["DesignerAssistant"])
    })

    it("says so when the conversation disappears while a turn runs, and starts none until the next message", async () => {
        const assistant = mockAssistant()
        renderAssistant()
        assistant.vanish = true
        await send("Hello")
        expect(await screen.findByTestId("widget-designer-assistant-expired")).toBeInTheDocument()
        expect(screen.queryByText("Hello")).not.toBeInTheDocument()
        expect(assistant.started).toHaveLength(1)
        expect(screen.getByTestId("widget-designer-assistant-message")).toBeInTheDocument()
    })

    it("lets the user choose the model among several, before the first message only, with no call to the server", async () => {
        const assistant = mockAssistant({models: ["m1", "m2"], turns: [[reply("Done.")]]})
        renderAssistant()
        const choice = await screen.findByTestId("widget-designer-assistant-model")
        expect(choice).toHaveTextContent("m1")
        fireEvent.mouseDown(await screen.findByRole("combobox"))
        fireEvent.click(await screen.findByTitle("m2"))
        await waitFor(() => expect(screen.getByTestId("widget-designer-assistant-model")).toHaveTextContent("m2"))
        expect(assistant.operations).toEqual(["DesignerAssistant"])
        await send("Hello")
        expect(await screen.findByText("Done.")).toBeInTheDocument()
        expect(screen.queryByTestId("widget-designer-assistant-model")).not.toBeInTheDocument()
        expect(screen.getByTestId("widget-designer-assistant-session-model")).toHaveTextContent("Model: m2")
        expect(assistant.started).toEqual(["m2"])
        expect(assistant.sessions).toHaveLength(1)
    })

    it("starts the session again with the other model when the model changes after a first message refused", async () => {
        const assistant = mockAssistant({models: ["m1", "m2"], failSends: 1})
        renderAssistant()
        await send("Hello")
        expect(await screen.findByTestId("widget-designer-assistant-failure")).toHaveTextContent("The message is refused.")
        expect(assistant.started).toEqual(["m1"])
        fireEvent.mouseDown(await screen.findByRole("combobox"))
        fireEvent.click(await screen.findByTitle("m2"))
        await waitFor(() => expect(assistant.operations).toContain("DesignerAssistantDelete"))
        await waitFor(() => expect(screen.getByTestId("widget-designer-assistant-model")).toHaveTextContent("m2"))
        fireEvent.click(screen.getByTestId("widget-designer-assistant-send"))
        expect(await screen.findByText("Answer 1.")).toBeInTheDocument()
        expect(assistant.started).toEqual(["m1", "m2"])
        expect(screen.getByTestId("widget-designer-assistant-session-model")).toHaveTextContent("Model: m2")
    })

    it("keeps the message when the session cannot be started, and starts it with the next one", async () => {
        const assistant = mockAssistant({failStarts: 1})
        renderAssistant()
        await send("Hello")
        expect(await screen.findByTestId("widget-designer-assistant-failure")).toHaveTextContent("The assistant is busy.")
        expect(screen.getByTestId("widget-designer-assistant-message")).toHaveValue("Hello")
        expect(assistant.sent).toEqual([])
        fireEvent.click(screen.getByTestId("widget-designer-assistant-send"))
        expect(await screen.findByText("Answer 1.")).toBeInTheDocument()
        expect(screen.queryByTestId("widget-designer-assistant-failure")).not.toBeInTheDocument()
        expect(assistant.sent).toEqual(["Hello"])
    })

    it("shows a failed turn and a cap reached as steps, and goes on", async () => {
        mockAssistant({
            turns: [
                [{kind: "ERROR", text: "The provider did not answer in time."}],
                [{kind: "CAP_REACHED", text: "The daily token budget is used up.", cap: "DAILY_BUDGET"}],
            ],
        })
        renderAssistant()
        await send("One")
        expect(await screen.findByTestId("widget-designer-assistant-error")).toHaveTextContent("The provider did not answer in time.")
        await idle()
        await send("Two")
        expect(await screen.findByTestId("widget-designer-assistant-cap")).toHaveTextContent("The daily token budget is used up.")
    })

    it("limits the length of a message and counts its characters", async () => {
        mockAssistant({maxMessageLength: 20})
        renderAssistant()
        const input = await screen.findByTestId("widget-designer-assistant-message")
        expect(input).toHaveAttribute("maxlength", "20")
        expect(screen.getByText("0 / 20")).toBeInTheDocument()
        fireEvent.change(input, {target: {value: "Hello"}})
        expect(screen.getByText("5 / 20")).toBeInTheDocument()
    })

    it("does not limit a message when the server gives no maximum length", async () => {
        mockAssistant({maxMessageLength: null})
        renderAssistant()
        const input = await screen.findByTestId("widget-designer-assistant-message")
        expect(input).not.toHaveAttribute("maxlength")
        expect(screen.queryByText(/\d+ \/ \d+/)).not.toBeInTheDocument()
    })

    describe("a new conversation", () => {

        it("is started from the turns cap, the refused message back in the input", async () => {
            const assistant = mockAssistant({models: ["m1", "m2"], maxTurns: 1})
            renderAssistant()
            fireEvent.mouseDown(await screen.findByRole("combobox"))
            fireEvent.click(await screen.findByTitle("m2"))
            await waitFor(() => expect(screen.getByTestId("widget-designer-assistant-model")).toHaveTextContent("m2"))
            await send("First")
            expect(await screen.findByText("Answer 1.")).toBeInTheDocument()
            await idle()
            await send("Second")
            const cap = await screen.findByTestId("widget-designer-assistant-cap")
            expect(cap).toHaveTextContent("This conversation has reached its limit of 1 turns.")
            await idle()

            fireEvent.click(within(cap).getByTestId("widget-designer-assistant-cap-new-conversation"))

            expect(await screen.findByTestId("widget-designer-assistant-renewed"))
                .toHaveTextContent("It starts from the draft as it is; the assistant does not remember the previous one.")
            expect(screen.queryByText("Answer 1.")).not.toBeInTheDocument()
            expect(screen.queryByTestId("widget-designer-assistant-cap")).not.toBeInTheDocument()
            expect(screen.getByTestId("widget-designer-assistant-message")).toHaveValue("Second")
            // Same model, which can still be changed: no session until the next message
            expect(assistant.started).toEqual(["m2"])
            expect(screen.getByTestId("widget-designer-assistant-model")).toHaveTextContent("m2")
            expect(assistant.sessions).toHaveLength(0)
            expect(assistant.operations).toContain("DesignerAssistantDelete")

            fireEvent.click(screen.getByTestId("widget-designer-assistant-send"))
            expect(await screen.findByText("Answer 1.")).toBeInTheDocument()
            expect(assistant.started).toEqual(["m2", "m2"])
            expect(assistant.sessions).toHaveLength(1)
        })

        it("is offered in the alert of the turns cap only", async () => {
            mockAssistant({turns: [[{kind: "CAP_REACHED", text: "The daily token budget is used up.", cap: "DAILY_BUDGET"}]]})
            renderAssistant()
            await send("One")
            const cap = await screen.findByTestId("widget-designer-assistant-cap")
            expect(within(cap).queryByTestId("widget-designer-assistant-cap-new-conversation")).not.toBeInTheDocument()
        })

        it("is started from the header at any time once there is a turn, after a confirmation", async () => {
            const assistant = mockAssistant({turns: [[{kind: "MODEL_REPLY", text: "Slow.", toolCalls: [], inputTokens: 1, outputTokens: 1}, reply("Done.")]]})
            renderAssistant()
            const button = await screen.findByTestId("widget-designer-assistant-new-conversation")
            expect(button).toBeDisabled()
            await send("Hello")
            await waitFor(() => expect(screen.getByTestId("widget-designer-assistant-running")).toBeInTheDocument())
            expect(button).toBeDisabled()
            expect(await screen.findByText("Done.")).toBeInTheDocument()
            await idle()
            expect(button).toBeEnabled()

            fireEvent.change(screen.getByTestId("widget-designer-assistant-message"), {target: {value: "Typed"}})
            fireEvent.click(button)
            expect(await screen.findByText("The current conversation is deleted. The new one starts from the draft as it is, and the assistant will not remember this one."))
                .toBeInTheDocument()
            expect(assistant.operations).not.toContain("DesignerAssistantDelete")
            fireEvent.click(screen.getByRole("button", {name: "Yes, start a new conversation"}))

            expect(await screen.findByTestId("widget-designer-assistant-renewed")).toBeInTheDocument()
            expect(screen.queryByText("Done.")).not.toBeInTheDocument()
            expect(screen.getByTestId("widget-designer-assistant-message")).toHaveValue("Typed")
            expect(screen.getByTestId("widget-designer-assistant-new-conversation")).toBeDisabled()
        })
    })

    it("warns when 5 turns or fewer are left", async () => {
        mockAssistant({maxTurns: 7})
        renderAssistant()
        await screen.findByTestId("widget-designer-assistant-message")
        expect(screen.queryByTestId("widget-designer-assistant-turns-left")).not.toBeInTheDocument()
        await send("1")
        expect(await screen.findByText("Answer 1.")).toBeInTheDocument()
        await idle()
        expect(screen.queryByTestId("widget-designer-assistant-turns-left")).not.toBeInTheDocument()
        await send("2")
        expect(await screen.findByTestId("widget-designer-assistant-turns-left")).toHaveTextContent("5 turns left in this conversation")
        for (const i of [3, 4, 5, 6]) {
            await idle()
            await send(String(i))
            expect(await screen.findByText(`Answer ${i}.`)).toBeInTheDocument()
        }
        expect(screen.getByTestId("widget-designer-assistant-turns-left")).toHaveTextContent("1 turn left in this conversation")
        await idle()
        await send("7")
        expect(await screen.findByText("Answer 7.")).toBeInTheDocument()
        expect(screen.getByTestId("widget-designer-assistant-turns-left"))
            .toHaveTextContent("No turn left in this conversation: start a new one to go on")
    })

    it("does not break when the assistant cannot be reached", async () => {
        global.fetch = jest.fn(async () => ({ok: false, status: 500, json: async () => ({})}))
        renderAssistant()
        expect(await screen.findByTestId("widget-designer-assistant-failure")).toHaveTextContent("Issue with GraphQL call.")
        expect(screen.queryByTestId("widget-designer-assistant-message")).not.toBeInTheDocument()
    })
})
