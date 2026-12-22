import {applyTransforms} from "@components/dashboards/view/transforms";
import {applyFormat} from "@components/dashboards/view/formatters";
import {computeDatasets, isBinding, resolveBinding, resolveOptions} from "@components/dashboards/view/bindings";

/**
 * Datasets, `$data`, `$var`, and the transforms, aggregations and formatters of #2286 - see
 * `doc/dev-guide/ui/widget-blocks.md`.
 */

const runs = [
    {stamp: "ui", status: "PASSED", duration: 30, time: "2026-12-01T11:00:00Z", tags: ["fast"]},
    {stamp: "ui", status: "FAILED", duration: 50, time: "2026-12-01T12:00:00Z", tags: ["slow", "flaky"]},
    {stamp: "api", status: "PASSED", duration: 20, time: "2026-12-03T12:00:00Z", tags: []},
    {stamp: "api", status: "WARNING", time: "2026-12-03T13:00:00Z"},
    {stamp: "docs", status: "PASSED", duration: 10, time: "2026-12-08T12:00:00Z", tags: ["fast"]},
]

describe("filter", () => {

    const filter = (condition, scope) => applyTransforms(runs, [{type: "filter", ...condition}], scope)
    const stamps = (items) => items.map(it => `${it.stamp}:${it.status}`)

    it("keeps the items equal, or not equal, to a value", () => {
        expect(stamps(filter({by: "/status", op: "eq", value: "FAILED"}))).toEqual(["ui:FAILED"])
        expect(filter({by: "/status", op: "ne", value: "PASSED"})).toHaveLength(2)
    })

    it("compares numbers, and timestamps as texts", () => {
        expect(filter({by: "/duration", op: "lt", value: 20})).toHaveLength(1)
        expect(filter({by: "/duration", op: "le", value: 20})).toHaveLength(2)
        expect(filter({by: "/duration", op: "gt", value: 30})).toHaveLength(1)
        expect(filter({by: "/duration", op: "ge", value: 30})).toHaveLength(2)
        expect(filter({by: "/time", op: "ge", value: "2026-12-03"})).toHaveLength(3)
    })

    it("never orders a number and a text, nor no value", () => {
        expect(filter({by: "/duration", op: "lt", value: "100"})).toEqual([])
        // The run without a duration is not "less than" anything
        expect(filter({by: "/duration", op: "lt", value: 1000})).toHaveLength(4)
    })

    it("keeps the items whose value is in a list", () => {
        expect(stamps(filter({by: "/status", op: "in", value: ["FAILED", "WARNING"]})))
            .toEqual(["ui:FAILED", "api:WARNING"])
    })

    it("keeps the items whose text contains a value", () => {
        expect(filter({by: "/stamp", op: "contains", value: "p"})).toHaveLength(2)
    })

    it("keeps the items with a value, or without one", () => {
        expect(filter({by: "/duration", op: "exists"})).toHaveLength(4)
        expect(stamps(filter({by: "/duration", op: "missing"}))).toEqual(["api:WARNING"])
    })

    it("compares with the value of a variable", () => {
        const scope = {variables: {status: "WARNING"}}
        expect(stamps(filter({by: "/status", op: "eq", value: {$var: "status"}}, scope))).toEqual(["api:WARNING"])
    })

    it("keeps the items matching all the filters in a row", () => {
        expect(applyTransforms(runs, [
            {type: "filter", by: "/stamp", op: "eq", value: "ui"},
            {type: "filter", by: "/status", op: "eq", value: "PASSED"},
        ])).toHaveLength(1)
    })

    it("gives no value for an unknown operator or without a pointer", () => {
        expect(filter({by: "/status", op: "like", value: "P"})).toBeUndefined()
        expect(filter({op: "eq", value: "P"})).toBeUndefined()
    })
})

describe("derive", () => {

    const totals = [{passed: 3, total: 4}, {passed: 0, total: 0}, {total: 2}]

    it("adds a ratio, a percent and a difference to each item", () => {
        expect(applyTransforms(totals, [{type: "derive", name: "rate", op: "percent", of: ["/passed", "/total"]}])
            .map(it => it.rate)).toEqual([75, undefined, undefined])
        expect(applyTransforms(totals, [{type: "derive", name: "r", op: "ratio", of: ["/passed", "/total"]}])[0].r).toBe(0.75)
        expect(applyTransforms(totals, [{type: "derive", name: "d", op: "difference", of: ["/total", "/passed"]}])[0].d).toBe(1)
    })

    it("takes literal numbers as operands", () => {
        expect(applyTransforms(totals, [{type: "derive", name: "half", op: "ratio", of: ["/total", 2]}])[0].half).toBe(2)
    })

    it("gives the seconds between two timestamps", () => {
        const items = [{start: "2026-12-01T10:00:00Z", end: "2026-12-01T10:02:05Z"}]
        expect(applyTransforms(items, [{type: "derive", name: "s", op: "between", of: ["/start", "/end"]}])[0].s).toBe(125)
    })

    it("leaves the items it is given unchanged", () => {
        applyTransforms(totals, [{type: "derive", name: "rate", op: "percent", of: ["/passed", "/total"]}])
        expect(totals[0]).toEqual({passed: 3, total: 4})
    })

    it("adds the field to the one object an aggregate gave", () => {
        expect(applyTransforms(runs, [
            {
                type: "aggregate", aggregate: {
                    total: {type: "count"},
                    passed: {type: "count", where: {by: "/status", op: "eq", value: "PASSED"}},
                }
            },
            {type: "derive", name: "rate", op: "percent", of: ["/passed", "/total"]},
        ])).toEqual({total: 5, passed: 3, rate: 60})
    })
})

describe("reshaping", () => {

    it("flattens the arrays of the items", () => {
        expect(applyTransforms(runs, [{type: "flatten", by: "/tags"}])).toEqual(["fast", "slow", "flaky", "fast"])
    })

    it("plucks a value of each item", () => {
        expect(applyTransforms(runs, [{type: "pluck", by: "/stamp"}])).toEqual(["ui", "ui", "api", "api", "docs"])
    })

    it("keeps the first item of each value", () => {
        expect(applyTransforms(runs, [{type: "distinct", by: "/stamp"}]).map(it => it.status))
            .toEqual(["PASSED", "PASSED", "PASSED"])
        expect(applyTransforms(["a", "b", "a", 1, "1"], [{type: "distinct"}])).toEqual(["a", "b", 1, "1"])
    })

    it("reverses the items", () => {
        expect(applyTransforms([1, 2, 3], [{type: "reverse"}])).toEqual([3, 2, 1])
    })

    it("takes the first and the last item", () => {
        expect(applyTransforms(runs, [{type: "first"}]).stamp).toBe("ui")
        expect(applyTransforms(runs, [{type: "last"}]).stamp).toBe("docs")
        expect(applyTransforms([], [{type: "first"}])).toBeUndefined()
    })
})

describe("reducers", () => {

    it("gives the min, the max and the average of the numbers, skipping the others", () => {
        expect(applyTransforms(runs, [{type: "min", by: "/duration"}])).toBe(10)
        expect(applyTransforms(runs, [{type: "max", by: "/duration"}])).toBe(50)
        expect(applyTransforms(runs, [{type: "avg", by: "/duration"}])).toBe(27.5)
        expect(applyTransforms([], [{type: "avg"}])).toBeUndefined()
        expect(applyTransforms([], [{type: "max"}])).toBeUndefined()
    })

    it("counts and sums only the items matching a condition", () => {
        const failed = {by: "/status", op: "ne", value: "PASSED"}
        expect(applyTransforms(runs, [{type: "count", where: failed}])).toBe(2)
        expect(applyTransforms(runs, [{type: "sum", by: "/duration", where: failed}])).toBe(50)
    })
})

describe("aggregations of groups", () => {

    it("adds the aggregations to each group", () => {
        expect(applyTransforms(runs, [{
            type: "group-by", by: "/stamp", aggregate: {
                runs: {type: "count"},
                failed: {type: "count", where: {by: "/status", op: "eq", value: "FAILED"}},
                longest: {type: "max", by: "/duration"},
            }
        }]).map(({key, runs, failed, longest}) => ({key, runs, failed, longest}))).toEqual([
            {key: "ui", runs: 2, failed: 1, longest: 50},
            {key: "api", runs: 2, failed: 0, longest: 20},
            {key: "docs", runs: 1, failed: 0, longest: 10},
        ])
    })
})

describe("bucket", () => {

    // In the time zone of the reader: the timestamps are around midday UTC, the same day in most zones
    const keys = (unit, aggregate) => applyTransforms(runs, [{type: "bucket", by: "/time", unit, aggregate}])

    it("groups by day, with the empty days between the first and the last", () => {
        const days = keys("day", {total: {type: "count"}})
        expect(days.map(it => [it.key, it.total])).toEqual([
            ["2026-12-01", 2], ["2026-12-02", 0], ["2026-12-03", 2], ["2026-12-04", 0], ["2026-12-05", 0],
            ["2026-12-06", 0], ["2026-12-07", 0], ["2026-12-08", 1],
        ])
        expect(days[1].items).toEqual([])
    })

    it("groups by week, a week starting on Monday", () => {
        // 2026-12-01 is a Tuesday
        expect(keys("week").map(it => [it.key, it.items.length])).toEqual([["2026-11-30", 4], ["2026-12-07", 1]])
    })

    it("groups by month", () => {
        expect(keys("month").map(it => it.key)).toEqual(["2026-12-01"])
    })

    it("skips the items without a timestamp, and sorts by date", () => {
        const shuffled = [{time: "2026-12-03T12:00:00Z"}, {}, {time: "2026-12-01T12:00:00Z"}]
        expect(applyTransforms(shuffled, [{type: "bucket", by: "/time", unit: "day"}]).map(it => it.key))
            .toEqual(["2026-12-01", "2026-12-02", "2026-12-03"])
    })

    it("fills the empty periods up to 1000 periods only, keeping the others beyond", () => {
        // An outlier timestamp would otherwise make hundreds of thousands of empty days
        const outlier = [{time: "1970-01-01T12:00:00Z"}, {time: "2026-12-01T12:00:00Z"}, {time: "2026-12-03T12:00:00Z"}]
        expect(applyTransforms(outlier, [{type: "bucket", by: "/time", unit: "day"}]).map(it => it.key))
            .toEqual(["1970-01-01", "2026-12-01", "2026-12-03"])
        // Exactly at the limit, the gaps are filled
        const days = [{time: "2026-01-01T12:00:00Z"}, {time: "2028-09-26T12:00:00Z"}]
        expect(applyTransforms(days, [{type: "bucket", by: "/time", unit: "day"}])).toHaveLength(1000)
    })

    it("needs a known unit", () => {
        expect(keys("year")).toBeUndefined()
    })
})

describe("lookup and threshold", () => {

    it("replaces a value by the one of its text", () => {
        const lookup = {type: "lookup", values: {FAILED: "error", "1": "one"}}
        expect(applyFormat("FAILED", lookup)).toBe("error")
        expect(applyFormat(1, lookup)).toBe("one")
        expect(applyFormat("PASSED", lookup)).toBe("PASSED")
        expect(applyFormat("PASSED", {...lookup, default: "neutral"})).toBe("neutral")
    })

    it("gives the tone of the highest step not above a number", () => {
        const threshold = {
            type: "threshold",
            steps: [{from: 70, tone: "warning"}, {from: 90, tone: "success"}],
            default: "error",
        }
        expect(applyFormat(95, threshold)).toBe("success")
        expect(applyFormat(90, threshold)).toBe("success")
        expect(applyFormat(87.4, threshold)).toBe("warning")
        expect(applyFormat(12, threshold)).toBe("error")
        expect(applyFormat("high", threshold)).toBe("error")
        expect(applyFormat(12, {...threshold, default: undefined})).toBeUndefined()
    })
})

describe("datasets", () => {

    const data = {branch: {runs}}

    it("are computed in their order, each one reading the ones above it", () => {
        const datasets = computeDatasets({
            runs: {$path: "/branch/runs"},
            failed: {$data: "/runs", transforms: [{type: "filter", by: "/status", op: "eq", value: "FAILED"}]},
            count: {$data: "/failed", transforms: [{type: "count"}]},
        }, data, {})
        expect(datasets.runs).toBe(runs)
        expect(datasets.failed).toHaveLength(1)
        expect(datasets.count).toBe(1)
    })

    it("do not read a dataset declared below, nor the current item", () => {
        const datasets = computeDatasets({
            first: {$data: "/second"},
            second: {$path: "/branch/runs"},
            item: {$item: "/runs"},
        }, data, {})
        expect(datasets.first).toBeUndefined()
        expect(datasets.item).toBeUndefined()
    })

    it("may filter with a variable", () => {
        const datasets = computeDatasets({
            mine: {$path: "/branch/runs", transforms: [{type: "filter", by: "/stamp", op: "eq", value: {$var: "stamp"}}]},
        }, data, {stamp: "docs"})
        expect(datasets.mine).toHaveLength(1)
    })

    it("are nothing for a view without any", () => {
        expect(computeDatasets(undefined, data, {})).toEqual({})
        expect(computeDatasets("none", data, {})).toEqual({})
    })
})

describe("$data and $var bindings", () => {

    const scope = {
        data: {},
        item: undefined,
        datasets: {summary: {rate: 87.38}, byDay: [{key: "2026-12-01"}]},
        variables: {branch: "main", limit: 2},
    }

    it("are bindings", () => {
        expect(isBinding({$data: "/summary"})).toBe(true)
        expect(isBinding({$var: "branch"})).toBe(true)
    })

    it("read a dataset, then transform and format it", () => {
        expect(resolveBinding({$data: "/byDay/0/key"}, scope)).toBe("2026-12-01")
        expect(resolveBinding({$data: "/summary/rate", format: {type: "number", decimals: 1}}, scope)).toBe("87.4")
        expect(resolveBinding({$data: "/byDay", transforms: [{type: "count"}]}, scope)).toBe(1)
    })

    it("read the value of a variable", () => {
        expect(resolveBinding({$var: "branch"}, scope)).toBe("main")
        expect(resolveBinding({$var: "other"}, scope)).toBeUndefined()
    })

    it("give no value with two sources", () => {
        expect(resolveBinding({$data: "/summary", $var: "branch"}, scope)).toBeUndefined()
    })

    it("are resolved in the options of a block", () => {
        expect(resolveOptions({value: {$data: "/summary/rate"}, title: {$var: "branch"}}, scope))
            .toEqual({value: 87.38, title: "main"})
    })
})
