import schema from "./viewSchema.json";
import {
    aggregationSpecs,
    blockTypes,
    blockOptionSpecs,
    conditionSpecs,
    formatterSpecs,
    newBlock,
    tones,
    transformSpecs,
} from "@components/dashboards/designer/blocks/viewSchemaModel";

describe("viewSchemaModel", () => {

    it("lists the registered blocks, with their names and descriptions", () => {
        expect(blockTypes(schema).map(it => it.key)).toEqual(["List", "Stat", "Table", "Text"])
        expect(blockTypes(schema).find(it => it.key === "Stat")).toEqual({
            key: "Stat",
            name: "Stat",
            description: "One value shown large.",
        })
        expect(blockTypes(null)).toEqual([])
    })

    it("gives the kind of each option of a block, from its schema", () => {
        const stat = blockOptionSpecs(schema, "Stat")
        expect(stat.map(it => [it.name, it.kind, it.required])).toEqual([
            ["title", "text", false],
            ["value", "value", true],
            ["unit", "text", false],
            ["tone", "tone", false],
            ["link", "text", false],
        ])
        const table = blockOptionSpecs(schema, "Table")
        expect(table.map(it => [it.name, it.kind])).toEqual([["rows", "array"], ["columns", "objects"]])
        expect(table[1].items.map(it => [it.name, it.kind, it.required])).toEqual([
            ["title", "text", true],
            ["cell", "block", true],
            ["tone", "tone", false],
        ])
        expect(blockOptionSpecs(schema, "List").map(it => it.kind)).toEqual(["array", "blocks", "tone"])
        // A choice of literals, or a value or a list of them: the first one is what the form edits
        expect(blockOptionSpecs(schema, "Text")[0].kind).toBe("value")
        expect(blockOptionSpecs(schema, "Unknown")).toEqual([])
    })

    it("reads the tones", () => {
        expect(tones(schema)).toEqual(["success", "warning", "error", "info", "neutral"])
    })

    it("reads the transforms and their arguments", () => {
        const specs = transformSpecs(schema)
        expect(specs.map(it => it.type)).toContain("bucket")
        const bucket = specs.find(it => it.type === "bucket")
        expect(bucket.args.map(it => [it.name, it.kind, it.required])).toEqual([
            ["by", "pointer", true],
            ["unit", "choice", true],
            ["aggregate", "aggregate", false],
        ])
        expect(bucket.args[1].choices).toEqual(["day", "week", "month"])
        expect(specs.find(it => it.type === "limit").args[0].kind).toBe("integer")
        expect(specs.find(it => it.type === "filter").args.map(it => it.kind)).toEqual(["pointer", "choice", "conditionValue"])
        expect(specs.find(it => it.type === "derive").args.map(it => it.kind)).toEqual(["string", "choice", "operands"])
        expect(specs.find(it => it.type === "count").args.map(it => it.kind)).toEqual(["condition"])
        expect(specs.find(it => it.type === "reverse").args).toEqual([])
    })

    it("reads the formatters, the aggregations and the condition", () => {
        const formatters = formatterSpecs(schema)
        expect(formatters.map(it => it.type)).toEqual(["date", "duration", "number", "lookup", "threshold"])
        expect(formatters.find(it => it.type === "lookup").args.map(it => it.kind)).toEqual(["map", "string"])
        const threshold = formatters.find(it => it.type === "threshold")
        expect(threshold.args[0].kind).toBe("objects")
        expect(threshold.args[0].items.map(it => [it.name, it.kind])).toEqual([["from", "number"], ["tone", "choice"]])
        expect(aggregationSpecs(schema).map(it => it.type)).toEqual(["count", "sum", "min", "max", "avg"])
        expect(conditionSpecs(schema).map(it => it.name)).toEqual(["by", "op", "value"])
    })

    it("creates a block with its required options", () => {
        expect(newBlock(schema, "Stat")).toEqual({type: "Stat", options: {value: ""}})
        expect(newBlock(schema, "Table")).toEqual({type: "Table", options: {rows: {"$path": ""}, columns: []}})
        expect(newBlock(schema, "List")).toEqual({type: "List", options: {items: {"$path": ""}, content: []}})
    })
})
