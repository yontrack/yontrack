import {
    addDataset,
    getIn,
    movedPath,
    moveIn,
    outlineOf,
    removeIn,
    renameDataset,
    scopeAt,
    setIn,
    shortValue,
} from "@components/dashboards/designer/blocks/viewEdit";
import {pointerTree} from "@components/dashboards/designer/blocks/pointerTree";

const view = {
    version: 1,
    datasets: {
        runs: {"$path": "/runs"},
        failed: {"$data": "/runs", transforms: [{type: "filter", by: "/status", op: "eq", value: "FAILED"}]},
    },
    blocks: [
        {type: "Stat", options: {title: "Runs", value: {"$data": "/runs", transforms: [{type: "count"}]}}},
        {
            type: "Table",
            options: {
                rows: {"$data": "/failed"},
                columns: [
                    {title: "Status", cell: {type: "Text", options: {content: {"$item": "/status"}}}},
                ],
            },
        },
        {type: "List", options: {items: {"$path": "/runs"}, content: [{type: "Text", options: {content: "x"}}]}},
    ],
}

const data = {runs: [{status: "PASSED", name: "a"}, {status: "FAILED", name: "b"}]}

describe("viewEdit", () => {

    it("sets a value keeping the order of the keys, and adds a new key at the end", () => {
        const changed = setIn(view, ["blocks", 0, "options", "title"], "All runs")
        expect(Object.keys(changed.blocks[0].options)).toEqual(["title", "value"])
        expect(changed.blocks[0].options.title).toBe("All runs")
        expect(view.blocks[0].options.title).toBe("Runs")
        expect(JSON.stringify(changed)).toBe(JSON.stringify(view).replace('"Runs"', '"All runs"'))
        const added = setIn(view, ["blocks", 0, "options", "unit"], "runs")
        expect(Object.keys(added.blocks[0].options)).toEqual(["title", "value", "unit"])
        expect(getIn(added, ["blocks", 0, "options", "unit"])).toBe("runs")
    })

    it("removes a key or an item of a list, and moves an item", () => {
        expect(removeIn(view, ["blocks", 0, "options", "title"]).blocks[0].options).toEqual({value: view.blocks[0].options.value})
        expect(removeIn(view, ["blocks", 1]).blocks.map(it => it.type)).toEqual(["Stat", "List"])
        expect(moveIn(view, ["blocks"], 0, 1).blocks.map(it => it.type)).toEqual(["Table", "Stat", "List"])
        // Out of the list: nothing moves
        expect(moveIn(view, ["blocks"], 0, -1)).toBe(view)
    })

    it("adds and renames datasets, in place", () => {
        const added = addDataset(view)
        expect(Object.keys(added.datasets)).toEqual(["runs", "failed", "dataset1"])
        expect(added.datasets.dataset1).toEqual({"$path": ""})
        expect(Object.keys(addDataset({version: 1, blocks: []}).datasets)).toEqual(["dataset1"])
        const renamed = renameDataset(view, "runs", "all")
        expect(Object.keys(renamed.datasets)).toEqual(["all", "failed"])
        // A name taken, or the same name, changes nothing
        expect(renameDataset(view, "runs", "failed")).toBe(view)
    })

    it("gives the outline of the view: the datasets, then the blocks, nested as they are", () => {
        const outline = outlineOf(view)
        expect(outline.datasets.map(it => [it.name, it.kind])).toEqual([["runs", "$path"], ["failed", "filter"]])
        expect(outline.blocks.map(it => [it.label, it.type, it.depth, JSON.stringify(it.path)])).toEqual([
            ["Runs", "Stat", 0, '["blocks",0]'],
            ["Table", "Table", 0, '["blocks",1]'],
            ["Status", "Text", 1, '["blocks",1,"options","columns",0,"cell"]'],
            ["List", "List", 0, '["blocks",2]'],
            ["Text", "Text", 1, '["blocks",2,"options","content",0]'],
        ])
        // What can be moved or removed: the items of a list of blocks
        expect(outline.blocks[0].list).toEqual({path: ["blocks"], index: 0, length: 3})
        expect(outline.blocks[2].list).toBeNull()
        expect(outline.blocks[4].list).toEqual({path: ["blocks", 2, "options", "content"], index: 0, length: 1})
        expect(outlineOf(null)).toEqual({datasets: [], blocks: []})
    })

    it("gives what a binding of a node reads: the datasets, and the first item of the rows it is in", () => {
        const scope = scopeAt(view, ["blocks", 1, "options", "columns", 0, "cell"], {data, variables: {}})
        expect(scope.datasets.failed).toEqual([{status: "FAILED", name: "b"}])
        expect(scope.item).toEqual({status: "FAILED", name: "b"})
        expect(scopeAt(view, ["blocks", 0], {data, variables: {}}).item).toBeUndefined()
        // A dataset only reads the datasets above it
        expect(Object.keys(scopeAt(view, ["datasets", "failed"], {data, variables: {}}).datasets)).toEqual(["runs"])
    })

    it("gives what an option read in each row reads: the first item of the rows of the block", () => {
        const table = ["blocks", 1]
        expect(scopeAt(view, table, {data, variables: {}}).item).toBeUndefined()
        expect(scopeAt(view, table, {data, variables: {}}, {inRows: true}).item).toEqual({status: "FAILED", name: "b"})
        expect(scopeAt(view, ["blocks", 2], {data, variables: {}}, {inRows: true}).item).toEqual({status: "PASSED", name: "a"})
        // A block without rows: no item
        expect(scopeAt(view, ["blocks", 0], {data, variables: {}}, {inRows: true}).item).toBeUndefined()
    })

    it("moves a path with the item of a list it is in", () => {
        const list = ["blocks", 1, "options", "columns"]
        expect(movedPath([...list, 0, "cell"], list, 0, 1)).toEqual([...list, 1, "cell"])
        expect(movedPath([...list, 1, "cell"], list, 0, 1)).toEqual([...list, 0, "cell"])
        expect(movedPath([...list, 2, "cell"], list, 0, 1)).toEqual([...list, 2, "cell"])
        expect(movedPath(["blocks", 0], list, 0, 1)).toEqual(["blocks", 0])
    })

    it("shortens a value", () => {
        expect(shortValue(undefined)).toBeNull()
        expect(shortValue(12)).toBe("12")
        expect(shortValue("PASSED")).toBe('"PASSED"')
        expect(shortValue([1, 2, 3])).toBe("[3 items] [1,2,3]")
        expect(shortValue([{name: "a".repeat(200)}]).length).toBeLessThanOrEqual(100)
    })

    it("gives the tree of a value, by pointer", () => {
        const tree = pointerTree(data)
        expect(tree.map(it => it.key)).toEqual(["/runs"])
        expect(tree[0].summary).toBe("[2]")
        expect(tree[0].children.map(it => it.key)).toEqual(["/runs/0", "/runs/1"])
        expect(tree[0].children[0].children.map(it => [it.key, it.summary])).toEqual([
            ["/runs/0/status", '"PASSED"'],
            ["/runs/0/name", '"a"'],
        ])
        // Escaped as JSON Pointer tokens
        expect(pointerTree({"a/b": 1})[0].key).toBe("/a~1b")
        expect(pointerTree(null)).toEqual([])
    })
})
