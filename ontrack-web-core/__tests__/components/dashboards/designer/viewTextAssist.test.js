import schema from "./viewSchema.json";
import {lineOfPointer, viewCompletions, viewProblemLines} from "@components/dashboards/designer/viewTextAssist";

const text = JSON.stringify({
    version: 1,
    blocks: [
        {type: "Stat", options: {title: "Runs", value: {"$path": "/runs", transforms: [{type: "count"}]}}},
        {type: "Text", options: {content: "a/b"}},
    ],
}, null, 2)

describe("viewTextAssist", () => {

    it("gives the line of a JSON Pointer in a JSON text", () => {
        const lines = text.split("\n")
        const lineOf = (fragment) => lines.findIndex(it => it.includes(fragment)) + 1
        expect(lineOfPointer(text, "")).toBe(1)
        expect(lineOfPointer(text, "/blocks")).toBe(lineOf('"blocks"'))
        expect(lineOfPointer(text, "/blocks/0/options/value/$path")).toBe(lineOf('"$path"'))
        expect(lineOfPointer(text, "/blocks/0/options/value/transforms/0/type")).toBe(lineOf('"count"'))
        expect(lineOfPointer(text, "/blocks/1")).toBe(lineOf('"type": "Text"') - 1)
        // What does not exist: the closest node which does
        expect(lineOfPointer(text, "/blocks/0/options/unit")).toBe(lineOf('"options": {'))
        // Not JSON: nothing
        expect(lineOfPointer('{"version": ', "/version")).toBeNull()
    })

    it("gives the problems of the view the line of their location", () => {
        const problems = viewProblemLines([
            {location: "/view/blocks/0/options/value/$path", message: "Wrong pointer"},
            {location: "/view", code: "VIEW_NOT_JSON", message: "Not JSON"},
        ], text)
        expect(problems).toEqual([
            {
                location: "/view/blocks/0/options/value/$path",
                message: "Wrong pointer",
                line: text.split("\n").findIndex(it => it.includes('"$path"')) + 1,
                column: 1,
            },
            {location: "/view", code: "VIEW_NOT_JSON", message: "Not JSON", line: 1, column: 1},
        ])
        // A text which is not JSON: the first line
        expect(viewProblemLines([{location: "/view/blocks", message: "x"}], "{")[0].line).toBe(1)
    })

    it("offers the keys and values the schema of the view allows", () => {
        const completions = viewCompletions(schema)
        const values = (meta) => completions.filter(it => it.meta === meta).map(it => it.value)
        expect(values("binding")).toEqual(["$path", "$data", "$item", "$var", "transforms", "format"])
        expect(values("block")).toEqual(["List", "Stat", "Table", "Text"])
        expect(values("transform")).toContain("bucket")
        expect(values("formatter")).toContain("threshold")
        expect(values("tone")).toEqual(["success", "warning", "error", "info", "neutral"])
        expect(values("operator")).toContain("contains")
        expect(values("view")).toEqual(["version", "datasets", "padding", "blocks", "type", "options", "repeat"])
        expect(values("option")).toContain("columns")
        expect(values("argument")).toContain("unit")
        // Each value once per meta
        expect(new Set(completions.map(it => `${it.meta}:${it.value}`)).size).toBe(completions.length)
        expect(viewCompletions(null).filter(it => it.meta === "block")).toEqual([])
    })
})
