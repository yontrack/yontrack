import {
    checkVariableValues,
    CONFIGURABLE_WIDGET_KEY,
    definitionAsWidget,
    formValue,
    graphQLVariables,
    storedValue,
    validateVariableValue,
} from "@components/dashboards/configurable/configurableWidget";
import {checkQueryDocument} from "@components/dashboards/configurable/queryDocument";

const pattern = {name: "pattern", label: "Pattern", type: "STRING", required: false, default: "yon"}
const count = {name: "count", label: "Count", type: "NUMBER", required: true, default: null}
const active = {name: "active", label: "Active only", type: "BOOLEAN", required: false, default: null}
const period = {name: "period", label: "Period", type: "CHOICE", required: false, default: "week", choices: ["day", "week"]}
const project = {name: "prj", label: "Project", type: "PROJECT", required: true, targets: {project: "p"}}
const branch = {
    name: "target",
    label: "Branch",
    type: "BRANCH",
    required: false,
    default: {project: "yontrack", branch: "main"},
    targets: {project: "bp", branch: "bb"},
}
const promotionLevel = {
    name: "level",
    label: "Promotion",
    type: "PROMOTION_LEVEL",
    required: false,
    targets: {project: "lp", branch: "lb", name: "ln"},
}
const validationStamp = {
    name: "stamp",
    label: "Validation",
    type: "VALIDATION_STAMP",
    required: false,
    targets: {name: "sn"},
}

describe("the document of a widget definition, before it runs", () => {

    it("accepts one query, named or not", () => {
        expect(checkQueryDocument("{ projects { name } }")).toEqual({ok: true})
        expect(checkQueryDocument("query Projects($p: String) { projects(pattern: $p) { name } }")).toEqual({ok: true})
    })

    it("accepts a query with its fragments", () => {
        expect(checkQueryDocument(`
            query { projects { ...P } }
            fragment P on Project { name }
        `)).toEqual({ok: true})
    })

    it("refuses a mutation", () => {
        const check = checkQueryDocument("mutation { deleteProject(input: {id: 1}) { errors { message } } }")
        expect(check.ok).toBe(false)
        expect(check.message).toBe("Only a query can run in a widget: this one is a mutation.")
    })

    it("refuses a subscription", () => {
        const check = checkQueryDocument("subscription { events { id } }")
        expect(check.ok).toBe(false)
        expect(check.message).toBe("Only a query can run in a widget: this one is a subscription.")
    })

    it("refuses several operations, even when all are queries", () => {
        const check = checkQueryDocument("query A { projects { name } } query B { projects { id } }")
        expect(check.ok).toBe(false)
        expect(check.message).toBe("A widget runs exactly one query: this document holds 2 operations.")
    })

    it("refuses a query hiding a mutation beside it", () => {
        expect(checkQueryDocument("query A { projects { name } } mutation B { x }").ok).toBe(false)
    })

    it("refuses a document without any operation", () => {
        const check = checkQueryDocument("fragment P on Project { name }")
        expect(check.ok).toBe(false)
        expect(check.message).toBe("A widget runs exactly one query: this document holds 0 operations.")
    })

    it("refuses what is not GraphQL, and what is not a text", () => {
        expect(checkQueryDocument("{ projects {").ok).toBe(false)
        expect(checkQueryDocument("").message).toBe("The widget definition has no query.")
        expect(checkQueryDocument("   ").ok).toBe(false)
        expect(checkQueryDocument(null).ok).toBe(false)
        expect(checkQueryDocument(undefined).ok).toBe(false)
        expect(checkQueryDocument({query: "x"}).ok).toBe(false)
    })
})

describe("a published definition offered as a widget", () => {

    it("is the configurable widget, with the defaults of its variables", () => {
        const widget = definitionAsWidget(
            {id: "d-1", name: "Projects", description: "My projects", variables: [pattern, count, branch]},
            {key: CONFIGURABLE_WIDGET_KEY, preferredHeight: 20},
        )
        expect(widget).toEqual({
            key: "home/Configurable",
            name: "Projects",
            description: "My projects",
            definitionId: "d-1",
            preferredHeight: 20,
            defaultConfig: {
                definition: "d-1",
                variables: {
                    pattern: "yon",
                    count: null,
                    target: {project: "yontrack", branch: "main"},
                },
            },
        })
    })

    it("has a height even when the configurable widget is not listed", () => {
        expect(definitionAsWidget({id: "d-1", name: "P", description: "", variables: []}, undefined).preferredHeight).toBe(20)
    })
})

describe("the values of a cell against the variables of its definition", () => {

    const variables = [pattern, count, active, period, project, branch, promotionLevel, validationStamp]
    const values = {
        pattern: "yon",
        count: 5,
        active: false,
        period: "day",
        prj: {project: "yontrack"},
        target: {project: "yontrack", branch: "main"},
        level: {project: "yontrack", branch: "main", name: "GOLD"},
        stamp: null,
    }

    it("has no problem when every variable has a value of its type", () => {
        expect(checkVariableValues(variables, values)).toEqual([])
    })

    it("accepts no value for a variable which is not required", () => {
        expect(checkVariableValues([pattern, active, period, branch], {
            pattern: null,
            active: null,
            period: null,
            target: null,
        })).toEqual([])
    })

    it("tells a variable which was added to the definition", () => {
        const {stamp, ...others} = values
        expect(checkVariableValues(variables, others)).toEqual([
            'The variable "Validation" was added to the definition.',
        ])
    })

    it("tells a value whose variable was removed from the definition", () => {
        expect(checkVariableValues(variables, {...values, old: "x"})).toEqual([
            'The value "old" is not a variable of the definition any longer.',
        ])
    })

    it("tells a value which is not of the type of its variable", () => {
        expect(checkVariableValues(variables, {
            ...values,
            pattern: 12,
            count: "5",
            active: "yes",
            period: "month",
            prj: "yontrack",
            target: {project: "yontrack"},
            level: {project: "yontrack", branch: "main"},
            stamp: ["x"],
        })).toEqual([
            'The value of "Pattern" is not a text.',
            'The value of "Count" is not a number.',
            'The value of "Active only" is not a boolean.',
            'The value of "Period" is not one of its choices.',
            'The value of "Project" is not a project.',
            'The value of "Branch" is not a branch.',
            'The value of "Promotion" is not a promotion level.',
            'The value of "Validation" is not a validation stamp.',
        ])
    })

    it("tells a required variable without a value", () => {
        expect(checkVariableValues([count, project], {count: null, prj: null})).toEqual([
            'The variable "Count" needs a value.',
            'The variable "Project" needs a value.',
        ])
    })

    it("takes whatever was stored", () => {
        expect(checkVariableValues([pattern], undefined)).toEqual([
            'The variable "Pattern" was added to the definition.',
        ])
        expect(checkVariableValues([pattern], null)).toHaveLength(1)
        expect(checkVariableValues([pattern], "text")).toHaveLength(1)
        expect(checkVariableValues([pattern], ["x"])).toHaveLength(1)
        expect(checkVariableValues(undefined, {})).toEqual([])
        // Nothing an object inherits is a value
        expect(checkVariableValues([{...pattern, name: "toString"}], {})).toHaveLength(1)
    })
})

describe("the GraphQL variables of the query", () => {

    it("are the values under the name of their variable, and the parts of an entity under its targets", () => {
        expect(graphQLVariables(
            [pattern, count, active, period, project, branch, promotionLevel, validationStamp],
            {
                pattern: "yon",
                count: 5,
                active: true,
                period: null,
                prj: {project: "yontrack"},
                target: {project: "yontrack", branch: "main"},
                level: {project: "other", branch: "release", name: "GOLD"},
                stamp: null,
            },
        )).toEqual({
            pattern: "yon",
            count: 5,
            active: true,
            period: null,
            p: "yontrack",
            bp: "yontrack",
            bb: "main",
            lp: "other",
            lb: "release",
            ln: "GOLD",
            sn: null,
        })
    })

    it("never send a value which has no variable", () => {
        expect(graphQLVariables([pattern], {pattern: "a", other: "b"})).toEqual({pattern: "a"})
    })
})

describe("the form of the values", () => {

    it("starts from the stored value, from the default of a variable which was added, and from nothing for a value of another type", () => {
        expect(formValue(pattern, {pattern: "abc"})).toBe("abc")
        expect(formValue(pattern, {pattern: null})).toBeUndefined()
        expect(formValue(pattern, {})).toBe("yon")
        expect(formValue(pattern, {pattern: 12})).toBeUndefined()
        expect(formValue(branch, {target: {project: "p"}})).toBeUndefined()
        expect(formValue(branch, undefined)).toEqual({project: "yontrack", branch: "main"})
    })

    it("stores no value as null, an empty text as no value, and a boolean as true or false", () => {
        expect(storedValue(pattern, "abc")).toBe("abc")
        expect(storedValue(pattern, "")).toBeNull()
        expect(storedValue(pattern, undefined)).toBeNull()
        expect(storedValue(count, 0)).toBe(0)
        expect(storedValue(active, undefined)).toBe(false)
        expect(storedValue(active, true)).toBe(true)
        expect(storedValue(period, undefined)).toBeNull()
        expect(storedValue(project, {project: "yontrack", branch: "ignored"})).toEqual({project: "yontrack"})
        expect(storedValue(branch, {project: "yontrack"})).toBeNull()
        expect(storedValue(promotionLevel, {project: "p", branch: "b", name: "GOLD"}))
            .toEqual({project: "p", branch: "b", name: "GOLD"})
    })

    it("requires the value of a required variable", () => {
        expect(validateVariableValue(count, undefined)).toBe("Count is required.")
        expect(validateVariableValue(count, 0)).toBeNull()
        expect(validateVariableValue(project, null)).toBe("Project is required.")
        expect(validateVariableValue(project, {project: "yontrack"})).toBeNull()
        expect(validateVariableValue(pattern, "")).toBeNull()
        // A switch always has a value
        expect(validateVariableValue({...active, required: true}, undefined)).toBeNull()
    })

    it("refuses an entity which is only partly selected, required or not", () => {
        expect(validateVariableValue(branch, {project: "yontrack"})).toBe("Branch is not completely selected.")
        expect(validateVariableValue(promotionLevel, {project: "p", branch: "b"}))
            .toBe("Promotion is not completely selected.")
        expect(validateVariableValue(branch, {})).toBeNull()
        expect(validateVariableValue(branch, null)).toBeNull()
    })
})
