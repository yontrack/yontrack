import {
    CHAT_PAGE,
    chartValues,
    chartWidgetContent,
    chatItems,
    chatPagePath,
    groupConversations,
    isChatShortcut,
    linkTarget,
    pageContext,
} from "@components/extension/ai/chat/chatModel";

describe("pageContext", () => {
    test.each([
        ["/project/[id]", "12", {type: "PROJECT", id: "12"}],
        ["/branch/[id]", "34", {type: "BRANCH", id: "34"}],
        ["/build/[id]", "56", {type: "BUILD", id: "56"}],
        ["/promotionLevel/[id]", "7", {type: "PROMOTION_LEVEL", id: "7"}],
        ["/validationStamp/[id]", "8", {type: "VALIDATION_STAMP", id: "8"}],
    ])("%s is a page about an entity", (pathname, id, expected) => {
        expect(pageContext({pathname, query: {id}})).toEqual(expected)
    })

    test("Any other page has no context", () => {
        expect(pageContext({pathname: "/", query: {}})).toBeNull()
        expect(pageContext({pathname: "/build/[id]/audit-trail", query: {id: "1"}})).toBeNull()
        expect(pageContext({pathname: "/ai/chat", query: {}})).toBeNull()
    })

    test("An ID which is not a number gives no context", () => {
        expect(pageContext({pathname: "/build/[id]", query: {id: "abc"}})).toBeNull()
        expect(pageContext({pathname: "/build/[id]", query: {}})).toBeNull()
        expect(pageContext(null)).toBeNull()
    })
})

describe("linkTarget", () => {
    const origin = "https://yontrack.example.com"

    test("A relative Yontrack path is internal", () => {
        expect(linkTarget("/build/12", origin)).toEqual({internal: "/build/12"})
        expect(linkTarget("/build/12?x=1#top", origin)).toEqual({internal: "/build/12?x=1#top"})
    })

    test("An absolute link to this instance is internal", () => {
        expect(linkTarget("https://yontrack.example.com/branch/3", origin)).toEqual({internal: "/branch/3"})
    })

    test("An https link elsewhere is external", () => {
        expect(linkTarget("https://github.com/yontrack", origin)).toEqual({external: "https://github.com/yontrack"})
    })

    test("Anything else is not a link", () => {
        expect(linkTarget("javascript:alert(1)", origin)).toBeNull()
        expect(linkTarget("http://insecure.example.com", origin)).toBeNull()
        expect(linkTarget("//evil.example.com/x", origin)).toBeNull()
        expect(linkTarget("data:text/html,hi", origin)).toBeNull()
        expect(linkTarget("relative/path", origin)).toBeNull()
        expect(linkTarget("", origin)).toBeNull()
        expect(linkTarget(undefined, origin)).toBeNull()
    })
})

describe("groupConversations", () => {
    const now = new Date("2026-12-28T15:00:00Z")
    const conversation = (id, lastActivity) => ({id, lastActivity})

    test("By Today, Last 7 days and Older, keeping their order, leaving out the empty groups", () => {
        const groups = groupConversations([
            conversation("a", "2026-12-28T14:00:00"),
            conversation("b", "2026-12-28T00:10:00"),
            conversation("c", "2026-12-25T10:00:00"),
            conversation("d", "2026-12-01T10:00:00"),
        ], now)
        expect(groups.map(g => [g.label, g.items.map(it => it.id)])).toEqual([
            ["Today", ["a", "b"]],
            ["Last 7 days", ["c"]],
            ["Older", ["d"]],
        ])
        expect(groupConversations([conversation("x", "2026-12-01T10:00:00")], now).map(g => g.label)).toEqual(["Older"])
        expect(groupConversations([], now)).toEqual([])
    })
})

describe("isChatShortcut", () => {
    const event = (props) => ({key: "j", altKey: false, metaKey: false, ctrlKey: false, shiftKey: false, ...props})
    test("Cmd+J and Ctrl+J", () => {
        expect(isChatShortcut(event({metaKey: true}))).toBe(true)
        expect(isChatShortcut(event({ctrlKey: true}))).toBe(true)
        expect(isChatShortcut(event({ctrlKey: true, key: "J"}))).toBe(true)
    })
    test("Not J alone, nor with Alt or Shift", () => {
        expect(isChatShortcut(event({}))).toBe(false)
        expect(isChatShortcut(event({ctrlKey: true, altKey: true}))).toBe(false)
        expect(isChatShortcut(event({ctrlKey: true, shiftKey: true}))).toBe(false)
        expect(isChatShortcut(event({ctrlKey: true, key: "k"}))).toBe(false)
    })
})

describe("chatPagePath", () => {
    test("The page, of a conversation or not", () => {
        expect(chatPagePath()).toBe(CHAT_PAGE)
        expect(chatPagePath("abc-1")).toBe(`${CHAT_PAGE}/abc-1`)
    })
})

describe("chatItems", () => {
    const steps = [
        {number: 1, turn: 1, kind: "USER_MESSAGE", text: "Is it ready?", context: {type: "BUILD", id: "12"}, toolCalls: [], toolResults: []},
        {
            number: 2, turn: 1, kind: "MODEL_REPLY", text: "Let me check.",
            toolCalls: [{id: "c1", name: "build_readiness", arguments: {}}, {id: "c2", name: "graphql_query", arguments: {}}],
            toolResults: []
        },
        {number: 3, turn: 1, kind: "TOOL_RESULTS", text: null, toolCalls: [], toolResults: [{toolCallId: "c1", name: "build_readiness", content: "{}"}]},
        {number: 4, turn: 1, kind: "TOOL_RESULTS", text: null, toolCalls: [], toolResults: [{toolCallId: "c2", name: "graphql_query", content: "{\"error\": \"Bad query\"}"}]},
        {number: 5, turn: 1, kind: "MODEL_REPLY", text: "| A | B |\n|---|---|\n| 1 | 2 |", toolCalls: [], toolResults: []},
        {number: 6, turn: 2, kind: "USER_MESSAGE", text: "Again", toolCalls: [], toolResults: []},
        {number: 7, turn: 2, kind: "CAP_REACHED", text: "Too many turns", cap: "TURNS_PER_SESSION", toolCalls: [], toolResults: []},
        {number: 8, turn: 3, kind: "USER_MESSAGE", text: "Hm", toolCalls: [], toolResults: []},
        {number: 9, turn: 3, kind: "ERROR", text: "Boom", toolCalls: [], toolResults: []},
    ]

    test("Messages, one step line per model reply calling tools, errors and caps", () => {
        expect(chatItems(steps)).toEqual([
            {key: "1", kind: "user", text: "Is it ready?", context: {type: "BUILD", id: "12"}},
            {key: "2", kind: "assistant", text: "Let me check."},
            {
                key: "2-tools", kind: "tools", running: false,
                calls: [
                    {id: "c1", name: "build_readiness", status: "done", message: null},
                    {id: "c2", name: "graphql_query", status: "failed", message: "Bad query"},
                ],
            },
            {key: "5", kind: "assistant", text: "| A | B |\n|---|---|\n| 1 | 2 |"},
            {key: "6", kind: "user", text: "Again", context: null},
            {key: "7", kind: "cap", text: "Too many turns", cap: "TURNS_PER_SESSION"},
            {key: "8", kind: "user", text: "Hm", context: null},
            {key: "9", kind: "error", text: "Boom"},
        ])
    })

    test("A tool without its result is running", () => {
        const items = chatItems(steps.slice(0, 2))
        expect(items[2].running).toBe(true)
        expect(items[2].calls.map(it => it.status)).toEqual(["running", "running"])
    })

    test("No step, no item", () => {
        expect(chatItems([])).toEqual([])
        expect(chatItems(undefined)).toEqual([])
    })
})

describe("charts", () => {
    const view = {version: 1, blocks: [{type: "ChartLine", options: {data: {"$path": "/builds"}, category: "/name", series: [{field: "/id", label: "ID"}]}}]}
    const chart = {
        title: "Builds",
        query: "query Builds($project: String!) { builds(project: $project) { id name } }",
        variables: [{name: "project", label: "Project", type: "STRING", required: true, default: "p"}],
        view,
    }
    const steps = [
        {number: 1, turn: 1, kind: "USER_MESSAGE", text: "Builds?", toolCalls: [], toolResults: []},
        {
            number: 2, turn: 1, kind: "MODEL_REPLY", text: null,
            toolCalls: [
                {id: "c1", name: "render_chart", arguments: {...chart, view: {version: 1, blocks: [{type: "Table"}]}}},
                {id: "c2", name: "render_chart", arguments: chart},
            ],
            toolResults: [],
        },
        {number: 3, turn: 1, kind: "TOOL_RESULTS", text: null, toolCalls: [], toolResults: [{toolCallId: "c1", name: "render_chart", content: "{\"valid\": false, \"problems\": []}"}]},
        {number: 4, turn: 1, kind: "TOOL_RESULTS", text: null, toolCalls: [], toolResults: [{toolCallId: "c2", name: "render_chart", content: "{\"valid\": true, \"rows\": 3}"}]},
        {number: 5, turn: 1, kind: "MODEL_REPLY", text: "Going down.", toolCalls: [], toolResults: []},
    ]

    test("A valid chart is an item after the step line of its call, an invalid one a failed call", () => {
        const items = chatItems(steps)
        expect(items.map(it => it.kind)).toEqual(["user", "tools", "chart", "assistant"])
        expect(items[1].calls.map(it => it.status)).toEqual(["failed", "done"])
        expect(items[1].calls[0].message).toBe("the chart was not valid")
        expect(items[2]).toEqual({
            key: "2-chart-c2",
            kind: "chart",
            id: "c2",
            title: "Builds",
            definition: {query: chart.query, variables: [{name: "project", label: "Project", type: "STRING", required: true, default: "p", choices: null, targets: null}], view},
        })
    })

    test("A chart waiting for its result is not shown yet", () => {
        expect(chatItems(steps.slice(0, 2)).map(it => it.kind)).toEqual(["user", "tools"])
    })

    test("A chart runs with the defaults of its variables", () => {
        expect(chartValues([
            {name: "project", type: "STRING", default: "p"},
            {name: "count", type: "NUMBER"},
        ])).toEqual({project: "p", count: null})
        expect(chartValues(undefined)).toEqual({})
    })

    test("Saved as a widget, a chart is the content of a new draft, named after its title", () => {
        const [item] = chatItems(steps).filter(it => it.kind === "chart")
        expect(chartWidgetContent(item)).toEqual({
            name: "Builds",
            description: "",
            query: chart.query,
            variables: item.definition.variables,
            view,
        })
    })
})
