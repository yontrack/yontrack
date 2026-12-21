import {
    conversationItems,
    hasTurn,
    lastStepNumber,
    mergeSteps,
    proposalContent,
    toolSummary,
} from "@components/dashboards/designer/assistant/designerConversation";

const view = {
    version: 1,
    blocks: [{type: "Stat", options: {title: "Projects", value: {"$path": "/projects"}}}],
}

const step = (number, kind, fields = {}) => ({
    number,
    turn: 1,
    kind,
    timestamp: "2026-12-20T10:00:00",
    text: null,
    toolCalls: [],
    toolResults: [],
    inputTokens: 0,
    outputTokens: 0,
    cap: null,
    ...fields,
})

const call = (id, name, args = {}) => ({id, name, arguments: args})
const result = (toolCallId, name, content) => ({toolCallId, name, content: JSON.stringify(content)})

describe("mergeSteps", () => {

    it("adds the new steps after the known ones, each step once", () => {
        const known = [step(1, "USER_MESSAGE"), step(2, "MODEL_REPLY")]
        const merged = mergeSteps(known, [step(2, "MODEL_REPLY"), step(3, "TOOL_RESULTS")])
        expect(merged.map(it => it.number)).toEqual([1, 2, 3])
    })

    it("keeps the steps by turn, then by number", () => {
        const merged = mergeSteps(
            [step(3, "USER_MESSAGE", {turn: 2})],
            [step(1, "USER_MESSAGE"), step(2, "MODEL_REPLY")],
        )
        expect(merged.map(it => it.number)).toEqual([1, 2, 3])
    })

    it("starts from nothing", () => {
        expect(mergeSteps(null, [step(1, "USER_MESSAGE")])).toHaveLength(1)
        expect(mergeSteps([], null)).toEqual([])
    })
})

describe("lastStepNumber and hasTurn", () => {

    it("are nothing for no steps", () => {
        expect(lastStepNumber([])).toBe(0)
        expect(hasTurn([])).toBe(false)
    })

    it("are the highest number, and whether the user said anything", () => {
        const steps = [step(1, "USER_MESSAGE"), step(4, "MODEL_REPLY"), step(2, "TOOL_RESULTS")]
        expect(lastStepNumber(steps)).toBe(4)
        expect(hasTurn(steps)).toBe(true)
    })
})

describe("toolSummary", () => {

    it("says what each tool of the designer does", () => {
        expect(toolSummary("widget_list_blocks", {})).toBe("Lists the blocks a view can use")
        expect(toolSummary("widget_list_blocks", {types: ["Stat", "Table"]})).toBe("Describes the blocks Stat, Table")
        expect(toolSummary("widget_list_blocks", {types: ["Stat", "Table", "List", "Text", "Chart"]}))
            .toBe("Describes the blocks Stat, Table, List and 2 more")
        expect(toolSummary("graphql_search_schema", {query: "promotion level"})).toBe("Searches the GraphQL schema for \"promotion level\"")
        expect(toolSummary("graphql_describe_type", {type: "Branch"})).toBe("Describes the GraphQL type Branch")
        expect(toolSummary("yontrack_lookup_entity", {type: "PROMOTION_LEVEL", name: "GOLD"})).toBe("Looks up the promotion level \"GOLD\"")
        expect(toolSummary("graphql_run_query", {query: "{ projects { name } }"})).toBe("Runs a GraphQL query")
        expect(toolSummary("widget_propose_definition", {})).toBe("Proposes a widget definition")
    })

    it("names a tool it does not know", () => {
        expect(toolSummary("some_tool", {})).toBe("Calls some_tool")
    })

    it("does without the arguments it expects", () => {
        expect(toolSummary("graphql_search_schema", null)).toBe("Searches the GraphQL schema")
        expect(toolSummary("graphql_describe_type", {})).toBe("Describes a GraphQL type")
        expect(toolSummary("yontrack_lookup_entity", {})).toBe("Looks up an entity")
    })
})

describe("proposalContent", () => {

    it("is the query, the variables and the view, the variables completed for the draft", () => {
        const content = proposalContent({
            query: "query P($project: String!) { projects(name: $project) { name } }",
            variables: [
                {name: "project", label: "Project", type: "PROJECT", targets: {project: "project"}},
                {name: "count", label: "Count", type: "NUMBER", required: true, default: 5},
            ],
            view,
        })
        expect(content.query).toContain("query P")
        expect(content.view).toEqual(view)
        expect(content.variables).toEqual([
            {
                name: "project", label: "Project", type: "PROJECT", required: false, default: null, choices: null,
                targets: {project: "project", branch: null, name: null},
            },
            {name: "count", label: "Count", type: "NUMBER", required: true, default: 5, choices: null, targets: null},
        ])
    })

    it("has no variables when none are proposed", () => {
        expect(proposalContent({query: "{ projects { name } }", view}).variables).toEqual([])
    })
})

describe("conversationItems", () => {

    it("shows the messages of the user and the replies of the model", () => {
        const items = conversationItems([
            step(1, "USER_MESSAGE", {text: "Number of projects"}),
            step(2, "MODEL_REPLY", {text: "Here it is."}),
        ])
        expect(items).toEqual([
            {key: "1", kind: "user", text: "Number of projects"},
            {key: "2", kind: "assistant", text: "Here it is."},
        ])
    })

    it("shows each tool call with a summary, running until its result is stored", () => {
        const items = conversationItems([
            step(1, "USER_MESSAGE", {text: "Hello"}),
            step(2, "MODEL_REPLY", {
                text: "Let me look.",
                toolCalls: [call("c1", "widget_list_blocks"), call("c2", "graphql_describe_type", {type: "Build"})],
            }),
            step(3, "TOOL_RESULTS", {toolResults: [result("c1", "widget_list_blocks", {blocks: []})]}),
        ])
        expect(items.slice(1)).toEqual([
            {key: "2", kind: "assistant", text: "Let me look."},
            {key: "2-c1", kind: "tool", name: "widget_list_blocks", summary: "Lists the blocks a view can use", status: "done", message: null},
            {key: "2-c2", kind: "tool", name: "graphql_describe_type", summary: "Describes the GraphQL type Build", status: "running", message: null},
        ])
    })

    it("shows a tool call which failed, with its error", () => {
        const items = conversationItems([
            step(1, "MODEL_REPLY", {toolCalls: [call("c1", "graphql_run_query", {query: "{ x }"})]}),
            step(2, "TOOL_RESULTS", {toolResults: [result("c1", "graphql_run_query", {error: "No field x"})]}),
        ])
        expect(items).toEqual([
            {key: "1-c1", kind: "tool", name: "graphql_run_query", summary: "Runs a GraphQL query", status: "failed", message: "No field x"},
        ])
    })

    it("pairs a proposal with its result by the ID of its call: valid, invalid, or being checked", () => {
        const proposed = {query: "{ projects { name } }", variables: [], view}
        const items = conversationItems([
            step(1, "MODEL_REPLY", {toolCalls: [call("c1", "widget_propose_definition", {query: "{ x }", view})]}),
            step(2, "TOOL_RESULTS", {
                toolResults: [result("c1", "widget_propose_definition", {
                    valid: false,
                    problems: [{location: "/query", code: "QUERY_INVALID", message: "No field x"}],
                })],
            }),
            step(3, "MODEL_REPLY", {toolCalls: [call("c2", "widget_propose_definition", proposed)]}),
            step(4, "TOOL_RESULTS", {toolResults: [result("c2", "widget_propose_definition", {valid: true})]}),
            step(5, "MODEL_REPLY", {toolCalls: [call("c3", "widget_propose_definition", proposed)]}),
        ])
        expect(items.map(it => [it.key, it.kind, it.status])).toEqual([
            ["1-c1", "proposal", "invalid"],
            ["3-c2", "proposal", "valid"],
            ["5-c3", "proposal", "checking"],
        ])
        expect(items[0].problems).toEqual([{location: "/query", code: "QUERY_INVALID", message: "No field x"}])
        // The proposal is read from the arguments of the call, never from its result
        expect(items[1].proposal).toEqual(proposalContent(proposed))
        expect(items[1].id).toBe("c2")
    })

    it("does not offer a proposal whose result is not JSON", () => {
        const items = conversationItems([
            step(1, "MODEL_REPLY", {toolCalls: [call("c1", "widget_propose_definition", {query: "{ x }", view})]}),
            step(2, "TOOL_RESULTS", {
                toolResults: [{toolCallId: "c1", name: "widget_propose_definition", content: "The tool failed."}],
            }),
        ])
        expect(items[0].status).toBe("invalid")
    })

    it("shows a failed turn and a cap reached as they are stored", () => {
        const items = conversationItems([
            step(1, "USER_MESSAGE", {text: "Hello"}),
            step(2, "ERROR", {text: "The provider did not answer in time."}),
            step(3, "USER_MESSAGE", {turn: 2, text: "Again"}),
            step(4, "CAP_REACHED", {turn: 2, text: "The daily token budget is used up.", cap: "DAILY_BUDGET"}),
        ])
        expect(items.slice(1)).toEqual([
            {key: "2", kind: "error", text: "The provider did not answer in time."},
            {key: "3", kind: "user", text: "Again"},
            {key: "4", kind: "cap", text: "The daily token budget is used up.", cap: "DAILY_BUDGET"},
        ])
    })

    it("shows nothing for a reply without text nor calls", () => {
        expect(conversationItems([step(1, "MODEL_REPLY", {text: "  "})])).toEqual([])
    })
})
