import {readPointer} from "@components/dashboards/view/pointer";
import {applyTransforms} from "@components/dashboards/view/transforms";
import {applyFormat} from "@components/dashboards/view/formatters";
import {displayText, isBinding, isBlock, resolveBinding, resolveOptions} from "@components/dashboards/view/bindings";

const data = {
    title: "Delivery",
    empty: null,
    zero: 0,
    off: false,
    "a/b": {"c~d": "escaped"},
    projects: [
        {
            name: "yontrack",
            status: "active",
            stars: 12,
            branches: [{name: "main", builds: 30}, {name: "release/6.0", builds: 5}],
        },
        {name: "chart", status: "archived", stars: 3, branches: []},
        {name: "docs", status: "active", branches: [{name: "main", builds: 7}]},
        {name: "cli", status: "active", stars: 12, branches: null},
    ],
    numbers: [3, 10, 1],
    mixed: ["b", 10, null, "a", 2, true],
}

describe("JSON pointer", () => {

    it("reads the whole value with an empty pointer", () => {
        expect(readPointer(data, "")).toBe(data)
    })

    it("reads properties and array items", () => {
        expect(readPointer(data, "/title")).toBe("Delivery")
        expect(readPointer(data, "/projects/1/name")).toBe("chart")
        expect(readPointer(data, "/projects/0/branches/1/builds")).toBe(5)
    })

    it("keeps the values which are falsy but present", () => {
        expect(readPointer(data, "/zero")).toBe(0)
        expect(readPointer(data, "/off")).toBe(false)
    })

    it("unescapes ~1 and ~0", () => {
        expect(readPointer(data, "/a~1b/c~0d")).toBe("escaped")
    })

    it("gives no value for a path leading nowhere, and never throws", () => {
        expect(readPointer(data, "/nope")).toBeUndefined()
        expect(readPointer(data, "/nope/deeper/still")).toBeUndefined()
        expect(readPointer(data, "/title/length")).toBeUndefined()
        expect(readPointer(data, "/projects/12")).toBeUndefined()
        expect(readPointer(data, "/projects/-1")).toBeUndefined()
        expect(readPointer(data, "/projects/01")).toBeUndefined()
        expect(readPointer(data, "/projects/name")).toBeUndefined()
        expect(readPointer(undefined, "/title")).toBeUndefined()
        expect(readPointer(null, "")).toBeUndefined()
    })

    it("gives no value for null", () => {
        expect(readPointer(data, "/empty")).toBeUndefined()
        expect(readPointer(data, "/empty/name")).toBeUndefined()
    })

    it("gives no value for a pointer which is not one", () => {
        expect(readPointer(data, "title")).toBeUndefined()
        expect(readPointer(data, 12)).toBeUndefined()
        expect(readPointer(data, undefined)).toBeUndefined()
    })

    it("never reads what an object inherits", () => {
        expect(readPointer(data, "/constructor")).toBeUndefined()
        expect(readPointer(data, "/__proto__")).toBeUndefined()
        expect(readPointer(data, "/projects/length")).toBeUndefined()
        expect(readPointer(data, "/toString")).toBeUndefined()
    })
})

describe("Transforms", () => {

    const names = (items) => items.map(it => it.name)

    it("returns the array itself without any transform", () => {
        expect(applyTransforms(data.numbers, undefined)).toEqual([3, 10, 1])
        expect(applyTransforms(data.numbers, [])).toEqual([3, 10, 1])
    })

    describe("sort", () => {
        it("sorts numbers as numbers, ascending by default", () => {
            expect(applyTransforms(data.numbers, [{type: "sort"}])).toEqual([1, 3, 10])
        })
        it("sorts in descending order", () => {
            expect(applyTransforms(data.numbers, [{type: "sort", order: "desc"}])).toEqual([10, 3, 1])
        })
        it("sorts by a pointer in each item, as text", () => {
            expect(names(applyTransforms(data.projects, [{type: "sort", by: "/name"}])))
                .toEqual(["chart", "cli", "docs", "yontrack"])
        })
        it("is stable and puts the items without a value last, in both orders", () => {
            expect(names(applyTransforms(data.projects, [{type: "sort", by: "/stars"}])))
                .toEqual(["chart", "yontrack", "cli", "docs"])
            expect(names(applyTransforms(data.projects, [{type: "sort", by: "/stars", order: "desc"}])))
                .toEqual(["yontrack", "cli", "chart", "docs"])
        })
        it("sorts numbers before anything else", () => {
            expect(applyTransforms(data.mixed, [{type: "sort"}])).toEqual([2, 10, "a", "b", true, null])
        })
        it("does not change the array it is given", () => {
            applyTransforms(data.numbers, [{type: "sort"}])
            expect(data.numbers).toEqual([3, 10, 1])
        })
    })

    describe("limit", () => {
        it("keeps the first items", () => {
            expect(applyTransforms(data.numbers, [{type: "limit", count: 2}])).toEqual([3, 10])
            expect(applyTransforms(data.numbers, [{type: "limit", count: 0}])).toEqual([])
            expect(applyTransforms(data.numbers, [{type: "limit", count: 50}])).toEqual([3, 10, 1])
        })
        it("gives no value without a valid count", () => {
            expect(applyTransforms(data.numbers, [{type: "limit"}])).toBeUndefined()
            expect(applyTransforms(data.numbers, [{type: "limit", count: -1}])).toBeUndefined()
            expect(applyTransforms(data.numbers, [{type: "limit", count: "2"}])).toBeUndefined()
        })
    })

    describe("count", () => {
        it("counts the items", () => {
            expect(applyTransforms(data.projects, [{type: "count"}])).toBe(4)
            expect(applyTransforms([], [{type: "count"}])).toBe(0)
        })
    })

    describe("sum", () => {
        it("adds the items", () => {
            expect(applyTransforms(data.numbers, [{type: "sum"}])).toBe(14)
            expect(applyTransforms([], [{type: "sum"}])).toBe(0)
        })
        it("adds a number of each item, what is not a number counting for 0", () => {
            expect(applyTransforms(data.projects, [{type: "sum", by: "/stars"}])).toBe(27)
            expect(applyTransforms(data.mixed, [{type: "sum"}])).toBe(12)
            expect(applyTransforms(["4", 1], [{type: "sum"}])).toBe(1)
        })
    })

    describe("group-by", () => {
        it("groups the items in the order the values are met", () => {
            const groups = applyTransforms(data.projects, [{type: "group-by", by: "/status"}])
            expect(groups.map(it => it.key)).toEqual(["active", "archived"])
            expect(names(groups[0].items)).toEqual(["yontrack", "docs", "cli"])
            expect(names(groups[1].items)).toEqual(["chart"])
        })
        it("groups the items without a value under a null key", () => {
            const groups = applyTransforms(data.projects, [{type: "group-by", by: "/stars"}])
            expect(groups.map(it => it.key)).toEqual([12, 3, null])
            expect(names(groups[2].items)).toEqual(["docs"])
        })
        it("does not mix a number and the text of that number", () => {
            const groups = applyTransforms([{v: 1}, {v: "1"}, {v: 1}], [{type: "group-by", by: "/v"}])
            expect(groups).toEqual([
                {key: 1, items: [{v: 1}, {v: 1}]},
                {key: "1", items: [{v: "1"}]},
            ])
        })
        it("gives no value without a pointer", () => {
            expect(applyTransforms(data.projects, [{type: "group-by"}])).toBeUndefined()
        })
    })

    it("applies the transforms in their order", () => {
        const transforms = [
            {type: "group-by", by: "/status"},
            {type: "sort", by: "/key", order: "desc"},
            {type: "limit", count: 1},
        ]
        expect(applyTransforms(data.projects, transforms).map(it => it.key)).toEqual(["archived"])
        expect(applyTransforms(
            data.numbers,
            [{type: "sort", order: "desc"}, {type: "limit", count: 2}, {type: "sum"}]
        )).toBe(13)
    })

    it("gives no value when applied to anything but an array", () => {
        expect(applyTransforms("text", [{type: "count"}])).toBeUndefined()
        expect(applyTransforms({a: 1}, [{type: "count"}])).toBeUndefined()
        expect(applyTransforms(undefined, [{type: "count"}])).toBeUndefined()
    })

    it("gives no value for a transform placed after a count or a sum", () => {
        expect(applyTransforms(data.numbers, [{type: "count"}, {type: "limit", count: 1}])).toBeUndefined()
        expect(applyTransforms(data.numbers, [{type: "sum"}, {type: "count"}])).toBeUndefined()
    })

    it("gives no value for an unknown transform, or for transforms which are not a list", () => {
        expect(applyTransforms(data.numbers, [{type: "reverse"}])).toBeUndefined()
        expect(applyTransforms(data.numbers, [null])).toBeUndefined()
        expect(applyTransforms(data.numbers, {type: "count"})).toBeUndefined()
    })
})

describe("Formatters", () => {

    const two = (n) => String(n).padStart(2, "0")
    const months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
    const iso = "2026-03-09T14:05:00Z"
    const local = new Date(iso)
    const day = `${local.getFullYear()} ${months[local.getMonth()]} ${two(local.getDate())}`
    const time = `${two(local.getHours())}:${two(local.getMinutes())}`

    it("returns the value itself without a formatter", () => {
        expect(applyFormat(12, undefined)).toBe(12)
    })

    describe("date", () => {
        it("displays a timestamp in the time zone of the reader, date and time by default", () => {
            expect(applyFormat(iso, {type: "date"})).toBe(`${day}, ${time}`)
            expect(applyFormat(iso, {type: "date", style: "datetime"})).toBe(`${day}, ${time}`)
        })
        it("displays the day or the time only", () => {
            expect(applyFormat(iso, {type: "date", style: "date"})).toBe(day)
            expect(applyFormat(iso, {type: "date", style: "time"})).toBe(time)
        })
        it("displays the time elapsed", () => {
            jest.useFakeTimers().setSystemTime(new Date("2026-03-09T17:05:00Z"))
            try {
                expect(applyFormat(iso, {type: "date", style: "relative"})).toBe("3 hours ago")
            } finally {
                jest.useRealTimers()
            }
        })
        it("leaves unchanged what is not a timestamp", () => {
            expect(applyFormat("yesterday", {type: "date"})).toBe("yesterday")
            expect(applyFormat(1741529100000, {type: "date"})).toBe(1741529100000)
            expect(applyFormat(true, {type: "date"})).toBe(true)
        })
    })

    describe("duration", () => {
        it("displays seconds by default, with the two largest units", () => {
            expect(applyFormat(7500, {type: "duration"})).toBe("2h 5m")
            expect(applyFormat(65, {type: "duration"})).toBe("1m 5s")
            expect(applyFormat(3600, {type: "duration"})).toBe("1h")
            expect(applyFormat(90061, {type: "duration"})).toBe("1d 1h")
            expect(applyFormat(86460, {type: "duration"})).toBe("1d")
            expect(applyFormat(12, {type: "duration"})).toBe("12s")
            expect(applyFormat(0, {type: "duration"})).toBe("0s")
        })
        it("takes the unit of the number", () => {
            expect(applyFormat(450, {type: "duration", unit: "milliseconds"})).toBe("450ms")
            expect(applyFormat(61500, {type: "duration", unit: "milliseconds"})).toBe("1m 1s")
            expect(applyFormat(125, {type: "duration", unit: "minutes"})).toBe("2h 5m")
            expect(applyFormat(36, {type: "duration", unit: "hours"})).toBe("1d 12h")
            expect(applyFormat(2, {type: "duration", unit: "days"})).toBe("2d")
            expect(applyFormat(1.5, {type: "duration", unit: "seconds"})).toBe("1s")
            expect(applyFormat(0.25, {type: "duration", unit: "seconds"})).toBe("250ms")
        })
        it("leaves unchanged what is not a positive number", () => {
            expect(applyFormat("12", {type: "duration"})).toBe("12")
            expect(applyFormat(-5, {type: "duration"})).toBe(-5)
            expect(applyFormat(12, {type: "duration", unit: "weeks"})).toBe(12)
        })
    })

    describe("number", () => {
        it("displays a number with the separators of the locale and its own decimals", () => {
            expect(applyFormat(1234567.891, {type: "number"}))
                .toBe((1234567.891).toLocaleString(undefined, {maximumFractionDigits: 20}))
            expect(applyFormat(12, {type: "number"})).toBe("12")
        })
        it("displays a fixed number of decimals", () => {
            expect(applyFormat(12.3456, {type: "number", decimals: 1})).toBe("12.3")
            expect(applyFormat(12, {type: "number", decimals: 2})).toBe("12.00")
            expect(applyFormat(12.7, {type: "number", decimals: 0})).toBe("13")
        })
        it("displays the unit after the number, as it is written", () => {
            expect(applyFormat(87.25, {type: "number", decimals: 1, unit: "%"})).toBe("87.3%")
            expect(applyFormat(3, {type: "number", unit: " builds"})).toBe("3 builds")
        })
        it("leaves unchanged what is not a number", () => {
            expect(applyFormat("12", {type: "number", decimals: 1})).toBe("12")
            expect(applyFormat(NaN, {type: "number"})).toBe(NaN)
            expect(applyFormat(12.345, {type: "number", decimals: 40})).toBe(12.345)
        })
    })

    it("gives no value for no value", () => {
        expect(applyFormat(undefined, {type: "number"})).toBeUndefined()
        expect(applyFormat(null, {type: "date"})).toBeUndefined()
    })

    it("leaves the value unchanged for an unknown formatter", () => {
        expect(applyFormat(12, {type: "currency"})).toBe(12)
        expect(applyFormat(12, "number")).toBe(12)
    })
})

describe("Bindings", () => {

    const scope = (item) => ({data, item})

    it("tells a binding from a literal", () => {
        expect(isBinding({$path: "/title"})).toBe(true)
        expect(isBinding({$item: ""})).toBe(true)
        expect(isBinding("text")).toBe(false)
        expect(isBinding(12)).toBe(false)
        expect(isBinding(null)).toBe(false)
        expect(isBinding([{$path: ""}])).toBe(false)
        expect(isBinding({type: "Stat"})).toBe(false)
    })

    it("reads the result of the query with $path", () => {
        expect(resolveBinding({$path: "/projects/0/name"}, scope())).toBe("yontrack")
        expect(resolveBinding({$path: ""}, scope())).toBe(data)
    })

    it("reads the current item with $item", () => {
        expect(resolveBinding({$item: "/name"}, scope(data.projects[1]))).toBe("chart")
        expect(resolveBinding({$item: ""}, scope("main"))).toBe("main")
    })

    it("reads the whole result with $path whatever the current item", () => {
        expect(resolveBinding({$path: "/title"}, scope(data.projects[1]))).toBe("Delivery")
    })

    it("gives no value for $item without a current item", () => {
        expect(resolveBinding({$item: "/name"}, scope())).toBeUndefined()
        expect(resolveBinding({$item: ""}, scope())).toBeUndefined()
    })

    it("gives no value for a missing path, with or without transforms and format", () => {
        expect(resolveBinding({$path: "/nope"}, scope())).toBeUndefined()
        expect(resolveBinding({$path: "/nope", transforms: [{type: "count"}]}, scope())).toBeUndefined()
        expect(resolveBinding({$path: "/nope", format: {type: "number"}}, scope())).toBeUndefined()
        expect(resolveBinding({$path: "/empty", format: {type: "date"}}, scope())).toBeUndefined()
    })

    it("gives no value for a binding with both keywords, or with none", () => {
        expect(resolveBinding({$path: "/title", $item: "/name"}, scope(data.projects[0]))).toBeUndefined()
        expect(resolveBinding({transforms: []}, scope())).toBeUndefined()
        expect(resolveBinding(undefined, scope())).toBeUndefined()
    })

    it("evaluates the pointer, then the transforms, then the format", () => {
        expect(resolveBinding(
            {
                $path: "/projects",
                transforms: [{type: "sum", by: "/stars"}],
                format: {type: "number", decimals: 1, unit: " stars"},
            },
            scope()
        )).toBe("27.0 stars")
        expect(resolveBinding(
            {$item: "/branches", transforms: [{type: "sort", by: "/builds"}, {type: "limit", count: 1}]},
            scope(data.projects[0])
        )).toEqual([{name: "release/6.0", builds: 5}])
    })

    describe("options", () => {

        it("keeps the literals and resolves the bindings", () => {
            expect(resolveOptions(
                {title: "Projects", value: {$path: "/projects", transforms: [{type: "count"}]}, strong: true, size: 2},
                scope()
            )).toEqual({title: "Projects", value: 4, strong: true, size: 2})
        })

        it("gives no value to an option whose path is missing", () => {
            const options = resolveOptions({title: {$path: "/nope"}, value: {$item: "/name"}}, scope())
            expect(options.title).toBeUndefined()
            expect(options.value).toBeUndefined()
        })

        it("gives no options for no options", () => {
            expect(resolveOptions(undefined, scope())).toEqual({})
        })

        it("resolves the bindings of a list and of a list of objects", () => {
            expect(resolveOptions(
                {
                    content: ["Project ", {$item: "/name"}, " - ", {$path: "/title"}],
                    series: [{type: "line", name: {$item: "/status"}}],
                },
                scope(data.projects[1])
            )).toEqual({
                content: ["Project ", "chart", " - ", "Delivery"],
                series: [{type: "line", name: "archived"}],
            })
        })

        it("leaves the blocks an option holds as they are, since their current item is not known yet", () => {
            const cell = {type: "Text", options: {content: {$item: "/name"}}}
            const footer = {type: "Stat", options: {value: {$path: "/zero"}}, repeat: {$item: "/branches"}}
            const bare = {type: "Divider"}
            const options = resolveOptions(
                {
                    rows: {$path: "/projects"},
                    columns: [{title: {$path: "/title"}, cell}],
                    footer: [footer, bare],
                },
                scope(data.projects[0])
            )
            expect(options.rows).toBe(data.projects)
            expect(options.columns).toEqual([{title: "Delivery", cell}])
            expect(options.columns[0].cell).toBe(cell)
            expect(options.footer[0]).toBe(footer)
            expect(options.footer[1]).toBe(bare)
        })

        it("never reads a binding in the result of the query", () => {
            const hostile = {rows: [{$path: "/title"}], name: {$item: ""}}
            const options = resolveOptions(
                {rows: {$path: "/rows"}, name: {$path: "/name"}},
                {data: hostile, item: "x"}
            )
            expect(options.rows).toEqual([{$path: "/title"}])
            expect(options.name).toEqual({$item: ""})
        })

        it("tells a block from any other object", () => {
            expect(isBlock({type: "Stat"})).toBe(true)
            expect(isBlock({type: "Stat", options: {}, repeat: {$path: ""}})).toBe(true)
            expect(isBlock({type: "line", name: "x"})).toBe(false)
            expect(isBlock({type: 12})).toBe(false)
            expect(isBlock({$path: ""})).toBe(false)
            expect(isBlock("Stat")).toBe(false)
        })
    })

    describe("repeats", () => {

        // What the renderer does for a repeat: one scope per item, the item of the closest repeat only
        const repeat = (binding, parent) => {
            const items = resolveBinding(binding, parent)
            return Array.isArray(items) ? items.map(item => ({data: parent.data, item})) : []
        }

        it("gives each item to $item", () => {
            const scopes = repeat({$path: "/projects", transforms: [{type: "limit", count: 2}]}, scope())
            expect(scopes.map(it => resolveOptions({title: {$item: "/name"}}, it)))
                .toEqual([{title: "yontrack"}, {title: "chart"}])
        })

        it("repeats over an array of the current item, the inner item hiding the outer one", () => {
            const lines = repeat({$path: "/projects"}, scope()).flatMap(project =>
                repeat({$item: "/branches"}, project).map(branch => resolveOptions(
                    {
                        branch: {$item: "/name"},
                        // The outer item is out of reach: /stars is a field of the project
                        stars: {$item: "/stars"},
                        title: {$path: "/title"},
                    },
                    branch
                ))
            )
            expect(lines).toEqual([
                {branch: "main", stars: undefined, title: "Delivery"},
                {branch: "release/6.0", stars: undefined, title: "Delivery"},
                {branch: "main", stars: undefined, title: "Delivery"},
            ])
        })

        it("repeats nothing over what is not an array", () => {
            expect(repeat({$path: "/title"}, scope())).toEqual([])
            expect(repeat({$path: "/nope"}, scope())).toEqual([])
            expect(repeat({$item: "/branches"}, scope())).toEqual([])
        })
    })

    describe("display text", () => {
        it("displays a text, a number or a boolean, and nothing for no value", () => {
            expect(displayText("Delivery")).toBe("Delivery")
            expect(displayText(0)).toBe("0")
            expect(displayText(false)).toBe("false")
            expect(displayText(undefined)).toBe("")
            expect(displayText(null)).toBe("")
        })
        it("displays an object or an array as JSON, so that a wrong path can be seen", () => {
            expect(displayText({name: "main"})).toBe('{"name":"main"}')
            expect(displayText([1, 2])).toBe("[1,2]")
        })
    })
})
