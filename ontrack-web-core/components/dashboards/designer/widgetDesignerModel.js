import {entityParts, isValueOfType} from "@components/dashboards/configurable/configurableWidget";

/**
 * What the designer page works on, out of a draft of a widget definition. Everything here is pure.
 *
 * The *content* of the designer is what the author writes: `{name, description, query, variables,
 * viewText}`. The view is edited as a text, which is not JSON at every keystroke.
 */

/**
 * The content a new definition starts from: something which runs and displays at once, so that
 * the preview shows what each part does.
 */
export const STARTER_CONTENT = {
    name: "",
    description: "",
    query: "query Projects {\n  projects {\n    id\n    name\n  }\n}\n",
    variables: [],
    view: {
        version: 1,
        blocks: [
            {
                type: "Stat",
                options: {
                    title: "Projects",
                    value: {"$path": "/projects", transforms: [{type: "count"}]},
                },
            },
        ],
    },
}

/**
 * The types of a variable, as the author chooses them.
 */
export const VARIABLE_TYPES = [
    {value: "STRING", label: "Text"},
    {value: "NUMBER", label: "Number"},
    {value: "BOOLEAN", label: "Boolean"},
    {value: "CHOICE", label: "Choice"},
    {value: "PROJECT", label: "Project"},
    {value: "BRANCH", label: "Branch"},
    {value: "PROMOTION_LEVEL", label: "Promotion level"},
    {value: "VALIDATION_STAMP", label: "Validation stamp"},
]

const AREAS = ["query", "variables", "view"]

/**
 * The problems of a content, against the area of the page each belongs to: `header` for the name,
 * and one area per tab of the editor - `query`, `variables`, `view`.
 *
 * @param problems Problems as the validation gives them: `{location, code, message, line, column}`
 */
export const problemsByArea = (problems) => {
    const areas = {header: [], query: [], variables: [], view: []}
    ;(problems ?? []).forEach(problem => {
        const area = AREAS.find(it => problem.location === `/${it}` || problem.location?.startsWith(`/${it}/`))
        areas[area ?? "header"].push(problem)
    })
    return areas
}

/**
 * The text the author edits for a view.
 */
export const viewText = (view) =>
    view === null || view === undefined ? "" : JSON.stringify(view, null, 2)

/**
 * The view a text stands for.
 *
 * @return `{ok: true, view}` - `view` being `null` for an empty text - or `{ok: false, message}`
 * when the text is not JSON
 */
export const parseViewText = (text) => {
    if (typeof text !== 'string' || !text.trim()) {
        return {ok: true, view: null}
    }
    try {
        return {ok: true, view: JSON.parse(text)}
    } catch (error) {
        return {ok: false, message: `The view is not JSON: ${error.message}`}
    }
}

/**
 * The content the designer starts from, for a draft.
 */
export const draftContent = (draft) => ({
    name: draft.name ?? "",
    description: draft.description ?? "",
    query: draft.query ?? "",
    variables: draft.variables ?? [],
    viewText: viewText(draft.view),
})

/**
 * A variable to add to the ones of a definition: a text, under a name which is not taken.
 */
export const newVariable = (variables) => {
    const names = (variables ?? []).map(it => it.name)
    let index = 1
    while (names.includes(`variable${index}`)) index++
    return {
        name: `variable${index}`,
        label: `Variable ${index}`,
        type: "STRING",
        required: false,
        default: null,
        choices: null,
        targets: null,
    }
}

/**
 * A variable under another type. Its default was a value of the previous type and is dropped. A
 * choice has choices, and an entity has targets: the variables of the query which receive each
 * part of its value, named after the parts to start with.
 */
export const withVariableType = (variable, type) => {
    const parts = entityParts(type)
    return {
        ...variable,
        type,
        default: null,
        choices: type === 'CHOICE' ? (variable.choices ?? []) : null,
        targets: parts
            ? {
                project: variable.targets?.project ?? "project",
                branch: parts.includes('branch') ? (variable.targets?.branch ?? "branch") : null,
                name: parts.includes('name') ? (variable.targets?.name ?? "name") : null,
            }
            : null,
    }
}

/**
 * The variables the preview asks a sample value for: the ones which have a name already. A
 * variable without a label is shown under its name.
 */
export const previewVariables = (variables) =>
    (variables ?? [])
        .filter(variable => typeof variable.name === 'string' && variable.name !== '')
        .map(variable => ({...variable, label: variable.label || variable.name}))

/**
 * The sample values of the preview, one per variable: what was entered as long as it is still a
 * value of the type of the variable, its default otherwise, and `null` for no value. A value the
 * author cleared - entered as `null` - stays cleared.
 *
 * @param variables Variables of the content
 * @param entered Values entered so far, by name of variable
 */
export const sampleValues = (variables, entered) => {
    const values = {}
    previewVariables(variables).forEach(variable => {
        const value = entered?.[variable.name]
        if (isValueOfType(variable, value)) {
            values[variable.name] = value
        } else if (value === null) {
            values[variable.name] = null
        } else if (isValueOfType(variable, variable.default)) {
            values[variable.name] = variable.default
        } else {
            values[variable.name] = null
        }
    })
    return values
}

/**
 * The scope the definition has once published, and whether the author can change it.
 *
 * A new definition is published private; a draft opened on a published definition keeps the scope
 * of that definition. Private can be turned into shared by who can share it, and shared stays
 * shared: unsharing does not exist.
 *
 * @param published The published definition the draft was opened on, `null` for a new definition
 * @param canShare If the user holds `DashboardSharing`
 * @return `{initial, editable}`
 */
export const scopeChoice = ({published, canShare}) => {
    if (!published) {
        return {initial: "PRIVATE", editable: canShare === true}
    } else if (published.scope === 'SHARED') {
        return {initial: "SHARED", editable: false}
    } else {
        return {initial: "PRIVATE", editable: published.authorizations?.share === true}
    }
}
