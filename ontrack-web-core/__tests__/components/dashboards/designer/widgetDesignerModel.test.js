import {
    draftContent,
    newVariable,
    parseViewText,
    previewVariables,
    problemsByArea,
    sampleValues,
    scopeChoice,
    viewText,
    withVariableType,
} from "@components/dashboards/designer/widgetDesignerModel";

describe("widgetDesignerModel", () => {

    describe("problemsByArea", () => {

        it("puts each problem against the area its location belongs to", () => {
            const problems = [
                {location: "/name", code: "NAME_REQUIRED", message: "A name"},
                {location: "/query", code: "QUERY_SYNTAX", message: "Not GraphQL", line: 2, column: 4},
                {location: "/variables/0", code: "VARIABLE_INVALID", message: "No label"},
                {location: "/view/blocks/0/options/title", code: "VIEW_INVALID", message: "No title"},
                {location: "/view", code: "VIEW_REQUIRED", message: "No view"},
            ]
            const areas = problemsByArea(problems)
            expect(areas.header.map(it => it.code)).toEqual(["NAME_REQUIRED"])
            expect(areas.query.map(it => it.code)).toEqual(["QUERY_SYNTAX"])
            expect(areas.variables.map(it => it.code)).toEqual(["VARIABLE_INVALID"])
            expect(areas.view.map(it => it.code)).toEqual(["VIEW_INVALID", "VIEW_REQUIRED"])
        })

        it("has every area, empty, when there is no problem", () => {
            expect(problemsByArea(undefined)).toEqual({header: [], query: [], variables: [], view: []})
        })

        it("keeps under the header a problem whose location is none of the tabs", () => {
            expect(problemsByArea([{location: "/description", code: "X", message: "?"}]).header).toHaveLength(1)
        })
    })

    describe("the text of the view", () => {

        it("is the indented JSON of the view, and nothing for no view", () => {
            expect(viewText({version: 1, blocks: []})).toEqual('{\n  "version": 1,\n  "blocks": []\n}')
            expect(viewText(null)).toEqual("")
            expect(viewText(undefined)).toEqual("")
        })

        it("is parsed into a view", () => {
            expect(parseViewText('{"version": 1, "blocks": []}')).toEqual({ok: true, view: {version: 1, blocks: []}})
        })

        it("is no view when it is empty", () => {
            expect(parseViewText("  \n")).toEqual({ok: true, view: null})
        })

        it("is refused when it is not JSON, with the reason", () => {
            const parsed = parseViewText('{"version": 1,')
            expect(parsed.ok).toBe(false)
            expect(parsed.message).toMatch(/^The view is not JSON: /)
        })
    })

    describe("draftContent", () => {

        const definition = {
            id: "d-1",
            name: "Builds",
            description: "Last builds",
            query: "{ projects { id } }",
            state: "DRAFT",
            variables: [
                {name: "count", label: "Count", type: "NUMBER", required: true, default: 5, choices: null, targets: null},
            ],
            view: {version: 1, blocks: []},
        }

        it("is what the author writes, the view being a text", () => {
            expect(draftContent(definition)).toEqual({
                name: "Builds",
                description: "Last builds",
                query: "{ projects { id } }",
                variables: definition.variables,
                viewText: '{\n  "version": 1,\n  "blocks": []\n}',
            })
        })
    })

    describe("variables", () => {

        it("a new variable is a text, under a name which is not taken", () => {
            expect(newVariable([])).toEqual({
                name: "variable1",
                label: "Variable 1",
                type: "STRING",
                required: false,
                default: null,
                choices: null,
                targets: null,
            })
            expect(newVariable([{name: "variable1"}, {name: "variable2"}]).name).toEqual("variable3")
            expect(newVariable([{name: "variable2"}]).name).toEqual("variable1")
        })

        it("changing the type drops the default, which is of the previous type", () => {
            const variable = {name: "n", label: "N", type: "STRING", required: true, default: "abc", choices: null, targets: null}
            expect(withVariableType(variable, "NUMBER")).toEqual({...variable, type: "NUMBER", default: null})
        })

        it("a choice starts without any choice, and loses them when it is no longer one", () => {
            const variable = {name: "n", label: "N", type: "STRING", required: false, default: null, choices: null, targets: null}
            const choice = withVariableType(variable, "CHOICE")
            expect(choice.choices).toEqual([])
            expect(withVariableType({...choice, choices: ["a"]}, "STRING").choices).toBeNull()
        })

        it("an entity targets the variables of the query named after its parts, and loses them when it is no longer one", () => {
            const variable = {name: "n", label: "N", type: "STRING", required: false, default: null, choices: null, targets: null}
            expect(withVariableType(variable, "PROJECT").targets).toEqual({project: "project", branch: null, name: null})
            expect(withVariableType(variable, "BRANCH").targets).toEqual({project: "project", branch: "branch", name: null})
            const level = withVariableType(variable, "PROMOTION_LEVEL")
            expect(level.targets).toEqual({project: "project", branch: "branch", name: "name"})
            expect(withVariableType(level, "BOOLEAN").targets).toBeNull()
        })
    })

    describe("the preview", () => {

        const variables = [
            {name: "pattern", label: "Pattern", type: "STRING", required: true, default: "yon"},
            {name: "count", label: "Count", type: "NUMBER", required: false, default: null},
            {name: "", label: "Being written", type: "STRING", required: false, default: null},
        ]

        it("gives a sample value to the variables which have a name only", () => {
            expect(previewVariables(variables).map(it => it.name)).toEqual(["pattern", "count"])
        })

        it("a variable without a label is shown under its name", () => {
            expect(previewVariables([{name: "x", label: "", type: "STRING"}])[0].label).toEqual("x")
        })

        it("starts from the defaults", () => {
            expect(sampleValues(variables, {})).toEqual({pattern: "yon", count: null})
        })

        it("a value which was cleared stays cleared, whatever the default", () => {
            expect(sampleValues(variables, {pattern: null})).toEqual({pattern: null, count: null})
        })

        it("keeps what was entered, as long as it is of the type of the variable", () => {
            expect(sampleValues(variables, {pattern: "abc", count: "not a number", gone: 1}))
                .toEqual({pattern: "abc", count: null})
        })
    })

    describe("scopeChoice", () => {

        it("a new definition is private, and can be shared by who can share", () => {
            expect(scopeChoice({published: null, canShare: true})).toEqual({initial: "PRIVATE", editable: true})
            expect(scopeChoice({published: null, canShare: false})).toEqual({initial: "PRIVATE", editable: false})
        })

        it("a private definition can be shared by who can share it", () => {
            const published = {scope: "PRIVATE", authorizations: {share: true}}
            expect(scopeChoice({published, canShare: true})).toEqual({initial: "PRIVATE", editable: true})
            expect(scopeChoice({published: {...published, authorizations: {share: false}}, canShare: true}))
                .toEqual({initial: "PRIVATE", editable: false})
        })

        it("a shared definition stays shared", () => {
            expect(scopeChoice({published: {scope: "SHARED", authorizations: {share: false}}, canShare: true}))
                .toEqual({initial: "SHARED", editable: false})
        })
    })
})
